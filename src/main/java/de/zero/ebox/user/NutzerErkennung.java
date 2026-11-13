package de.zero.ebox.user;

import static de.zero.ebox.db.legacy.Tables.PERMISSION;
import static de.zero.ebox.db.legacy.Tables.ROLE;
import static de.zero.ebox.db.legacy.Tables.SESSIONS;
import static de.zero.ebox.db.legacy.Tables.TOKENAUTH_TOKENS;
import static de.zero.ebox.db.legacy.Tables.USERS;
import static de.zero.ebox.db.legacy.Tables.USERS_ROLES;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.jooq.DSLContext;
import org.jooq.Record2;
import org.jspecify.annotations.Nullable;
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
 */
@Service
public class NutzerErkennung {

	/** Drupal-Rolle „authenticated user“, die jeder angemeldete Nutzer implizit hat. */
	private static final int DRUPAL_AUTHENTICATED_RID = 2;

	/** Drupals Superuser; {@code user_access()} gibt für ihn immer TRUE zurück. */
	private static final int DRUPAL_SUPERUSER_UID = 1;

	private static final String RECHT_TOKENAUTH = "access tokenauth";

	private final DSLContext dsl;

	public NutzerErkennung(DSLContext dsl) {
		this.dsl = dsl;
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
				.and(USERS.UID.gt(0))
				.and(USERS.STATUS.eq((short) 1))
				.fetchOptional()
				.map(nutzer -> mitRollen(nutzer, Anmeldeweg.SESSION));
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

	/** Entspricht {@code user_access('access tokenauth', $account)} in Drupal 6. */
	private boolean darfTokenauth(int uid) {
		if (uid == DRUPAL_SUPERUSER_UID) {
			return true;
		}
		List<Integer> rids = new ArrayList<>(dsl.select(USERS_ROLES.RID).from(USERS_ROLES)
				.where(USERS_ROLES.UID.eq(uid)).fetch(USERS_ROLES.RID));
		rids.add(DRUPAL_AUTHENTICATED_RID);
		// permission.perm ist eine mit ", " getrennte Liste (user_access: explode(', ', $perm))
		return dsl.select(PERMISSION.PERM).from(PERMISSION).where(PERMISSION.RID.in(rids))
				.fetch(PERMISSION.PERM).stream()
				.filter(perm -> perm != null)
				.flatMap(perm -> Arrays.stream(perm.split(", ")))
				.anyMatch(RECHT_TOKENAUTH::equals);
	}
}
