package de.zero.ebox.user;

import static de.zero.ebox.db.legacy.Tables.ROLE;
import static de.zero.ebox.db.legacy.Tables.SESSIONS;
import static de.zero.ebox.db.legacy.Tables.TOKENAUTH_TOKENS;
import static de.zero.ebox.db.legacy.Tables.USERS;
import static de.zero.ebox.db.legacy.Tables.USERS_ROLES;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jooq.DSLContext;
import org.jooq.Record2;
import org.jspecify.annotations.Nullable;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

/**
 * Erkennt den aktuellen Nutzer nur lesend aus der gemeinsamen Datenbank, so wie Drupal 6 es tut
 * (Auth-Strategie, Etappe 1).
 *
 * <ol>
 * <li><b>Session</b> ({@code sess_read} in {@code includes/session.inc}): Zeile in {@code sessions}
 * mit der Session-ID aus dem Cookie, verknüpft mit {@code users}; gültig nur bei {@code uid > 0}
 * und {@code users.status = 1}. Eine Ablaufprüfung gibt es in Drupal nicht.</li>
 * <li><b>Token</b> ({@code tokenauth_init} in {@code sites/all/modules/tokenauth}): nur wenn die
 * Session keinen Nutzer ergibt (Session schlägt Token). Gültig, wenn der Token in
 * {@code tokenauth_tokens} zu einem Nutzer mit {@code status != 0} gehört und dieser das Recht
 * {@code access tokenauth} hat. Sonst Abbruch mit 403 → {@link UngueltigerTokenException}.</li>
 * <li>Sonst anonym.</li>
 * </ol>
 * Ein Keycloak-JWT ({@link #ausJwt(Jwt)}) gilt vor beidem; Drupal kennt es nicht (Auth-Etappe 3).
 */
@Service
public class NutzerErkennung {

	private static final String RECHT_TOKENAUTH = "access tokenauth";

	private final DSLContext dsl;

	private final DrupalRechte rechte;

	public NutzerErkennung(DSLContext dsl, DrupalRechte rechte) {
		this.dsl = dsl;
		this.rechte = rechte;
	}

	/**
	 * @param sessionId Wert des Drupal-Session-Cookies, falls mitgeschickt
	 * @param token Wert des Parameters {@code token}, falls vorhanden (auch leer)
	 * @throws UngueltigerTokenException wenn keine gültige Session besteht und der Token ungültig ist
	 */
	public AktuellerNutzer erkenne(@Nullable String sessionId, @Nullable String token) {
		if (sessionId != null && !sessionId.isEmpty()) {
			Optional<AktuellerNutzer> ausSession = ausSession(sessionId);
			if (ausSession.isPresent()) {
				return ausSession.get();
			}
		}
		if (token != null) {
			return ausToken(token).orElseThrow(UngueltigerTokenException::new);
		}
		return AktuellerNutzer.ANONYM;
	}

	private Optional<AktuellerNutzer> ausSession(String sessionId) {
		return dsl.select(USERS.UID, USERS.NAME)
				.from(SESSIONS)
				.join(USERS).on(USERS.UID.eq(SESSIONS.UID))
				.where(SESSIONS.SID.eq(sessionId))
				// abgelaufen wie das Cookie (E7/06); Drupals sess_gc lief nie (session.gc_probability 0 unter Debian)
				.and(SESSIONS.TIMESTAMP.ge(DrupalSessions.aeltesterGueltigerZeitstempel()))
				.and(USERS.UID.gt(0))
				.and(USERS.STATUS.eq((short) 1))
				.fetchOptional()
				.map(nutzer -> sessionRollen(sessionId)
						.map(rollen -> new AktuellerNutzer(nutzer.value1(), nutzer.value2(), rollen, Anmeldeweg.SESSION))
						.orElseGet(() -> mitRollen(nutzer, Anmeldeweg.SESSION)));
	}

	/** Rollen aus Keycloak, falls ebox-backend die Session beim Login angelegt hat. */
	private Optional<Set<Rolle>> sessionRollen(String sessionId) {
		return dsl.resultQuery("SELECT rollen FROM ebox.session_rollen WHERE sid = ?", sessionId)
				.fetchOptional(0, String[].class)
				.map(namen -> {
					java.util.EnumSet<Rolle> rollen = java.util.EnumSet.noneOf(Rolle.class);
					for (String name : namen) {
						rollen.add(Rolle.valueOf(name));
					}
					return Set.copyOf(rollen);
				});
	}

	private Optional<AktuellerNutzer> ausToken(String token) {
		if (token.isEmpty() || token.indexOf('\0') >= 0) {
			return Optional.empty();
		}
		return dsl.select(USERS.UID, USERS.NAME)
				.from(TOKENAUTH_TOKENS)
				.join(USERS).on(USERS.UID.eq(TOKENAUTH_TOKENS.UID))
				.where(TOKENAUTH_TOKENS.TOKEN.eq(token))
				.and(USERS.STATUS.ne((short) 0))
				.fetchOptional()
				.filter(nutzer -> darfTokenauth(nutzer.value1()))
				.map(nutzer -> mitRollen(nutzer, Anmeldeweg.TOKEN));
	}

	private AktuellerNutzer mitRollen(Record2<Integer, String> nutzer, Anmeldeweg anmeldeweg) {
		List<String> drupalRollen = dsl.select(ROLE.NAME)
				.from(ROLE)
				.join(USERS_ROLES).on(USERS_ROLES.RID.eq(ROLE.RID))
				.where(USERS_ROLES.UID.eq(nutzer.value1()))
				.fetch(ROLE.NAME);
		return new AktuellerNutzer(nutzer.value1(), nutzer.value2(), Rolle.ausDrupalRollen(drupalRollen), anmeldeweg);
	}

	/**
	 * Nutzer zu einem geprüften Keycloak-JWT: uid aus dem Claim {@code uid}, Name und Status aus Drupal (das
	 * Konto muss aktiv sein), Rollen aus {@code realm_access.roles}.
	 *
	 * @throws UngueltigesJwtException ohne {@code uid} oder ohne aktives Drupal-Konto
	 */
	public AktuellerNutzer ausJwt(Jwt jwt) {
		Object claim = jwt.getClaims().get("uid");
		int uid;
		try {
			uid = claim instanceof Number zahl ? zahl.intValue() : Integer.parseInt(String.valueOf(claim));
		}
		catch (NumberFormatException e) {
			throw new UngueltigesJwtException("kein Claim uid");
		}
		String name = dsl.select(USERS.NAME).from(USERS)
				.where(USERS.UID.eq(uid)).and(USERS.UID.gt(0)).and(USERS.STATUS.eq((short) 1))
				.fetchOptional(USERS.NAME)
				.orElseThrow(() -> new UngueltigesJwtException("kein aktives Drupal-Konto"));
		return new AktuellerNutzer(uid, name, Rolle.ausKeycloakRollen(realmRollen(jwt)), Anmeldeweg.JWT);
	}

	private static List<String> realmRollen(Jwt jwt) {
		Map<String, Object> realmAccess = jwt.getClaimAsMap("realm_access");
		if (realmAccess != null && realmAccess.get("roles") instanceof Collection<?> rollen) {
			return rollen.stream().map(String::valueOf).toList();
		}
		return List.of();
	}

	/** Entspricht {@code user_access('access tokenauth', $account)} in Drupal 6. */
	private boolean darfTokenauth(int uid) {
		return rechte.hat(uid, RECHT_TOKENAUTH);
	}
}
