package de.zero.ebox.user;

import static de.zero.ebox.db.legacy.Tables.SESSIONS;
import static de.zero.ebox.db.legacy.Tables.USERS;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Set;

import org.jooq.DSLContext;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Legt nach einem erfolgreichen Login eine Drupal-Session an, damit Drupal (rssdl auf {@code node/*}, Drupal-UI)
 * und ebox-backend den Nutzer über das Cookie {@code SESS…} erkennen, solange Drupal läuft (Auth-Strategie,
 * Etappe 3). Entspricht {@code user_authenticate_finalize()} + {@code sess_regenerate()} + {@code sess_write()}.
 */
@Service
public class DrupalSessions {

	/** {@code session.cookie_lifetime} aus Drupals {@code settings.php}. */
	static final Duration COOKIE_LAUFZEIT = Duration.ofSeconds(2_600_000);

	private static final SecureRandom ZUFALL = new SecureRandom();

	private final DSLContext dsl;

	private final DrupalProperties drupal;

	public DrupalSessions(DSLContext dsl, DrupalProperties drupal) {
		this.dsl = dsl;
		this.drupal = drupal;
	}

	/**
	 * Schreibt die Session-Zeile und setzt {@code users.login} und {@code users.access} auf jetzt. Die Rollen (aus
	 * Keycloak) merkt sich ebox-backend zur Session ({@code ebox.session_rollen}), weil Drupal z. B. Uploader nicht kennt;
	 * sie gelten bis zum nächsten Login.
	 *
	 * @return neue Session-ID (32 Hex-Zeichen wie PHPs Standard-Session-ID)
	 */
	@Transactional
	public String anlegen(int uid, Set<Rolle> rollen) {
		byte[] zufall = new byte[16];
		ZUFALL.nextBytes(zufall);
		String sid = HexFormat.of().formatHex(zufall);
		int jetzt = (int) (System.currentTimeMillis() / 1000);
		dsl.update(USERS).set(USERS.LOGIN, jetzt).set(USERS.ACCESS, jetzt).where(USERS.UID.eq(uid)).execute();
		// keine IP in hostname (Zugriff verschärfen); session leer wie nach einem frischen Login
		dsl.insertInto(SESSIONS)
				.set(SESSIONS.UID, uid).set(SESSIONS.SID, sid).set(SESSIONS.HOSTNAME, "")
				.set(SESSIONS.TIMESTAMP, jetzt).set(SESSIONS.CACHE, 0).set(SESSIONS.SESSION, new byte[0])
				.execute();
		dsl.query("DELETE FROM ebox.session_rollen WHERE angelegt < now() - make_interval(secs => ?)",
				COOKIE_LAUFZEIT.toSeconds()).execute();
		dsl.query("INSERT INTO ebox.session_rollen (sid, rollen) VALUES (?, ?)", sid,
				rollen.stream().map(Rolle::name).sorted().toArray(String[]::new)).execute();
		return sid;
	}

	/** Unix-Zeit, ab der eine Session noch gilt: Zeile nicht älter als die Laufzeit des Cookies. */
	public static int aeltesterGueltigerZeitstempel() {
		return (int) (System.currentTimeMillis() / 1000 - COOKIE_LAUFZEIT.toSeconds());
	}

	/**
	 * Löscht abgelaufene Sessions und deren Rollen (E7/06). Bis E7 hätte das Drupals {@code sess_gc} tun sollen, das
	 * unter Debian ({@code session.gc_probability = 0}) aber nie lief.
	 *
	 * @return Anzahl gelöschter Session-Zeilen
	 */
	@Transactional
	public int abgelaufeneLoeschen() {
		int geloescht = dsl.deleteFrom(SESSIONS).where(SESSIONS.TIMESTAMP.lt(aeltesterGueltigerZeitstempel())).execute();
		dsl.query("DELETE FROM ebox.session_rollen r WHERE angelegt < now() - make_interval(secs => ?)"
				+ " OR NOT EXISTS (SELECT 1 FROM public.sessions s WHERE s.sid = r.sid)", COOKIE_LAUFZEIT.toSeconds())
				.execute();
		return geloescht;
	}

	/** Cookie wie PHP es für die Drupal-Session setzt, zusätzlich {@code HttpOnly} und bei https {@code Secure}. */
	public ResponseCookie cookie(String sid) {
		ResponseCookie.ResponseCookieBuilder cookie = ResponseCookie.from(drupal.effektiverSessionCookieName(), sid)
				.path("/").maxAge(COOKIE_LAUFZEIT).httpOnly(true).secure(drupal.https());
		String domain = drupal.sessionCookieDomain();
		if (domain != null) {
			cookie.domain(domain);
		}
		return cookie.build();
	}
}
