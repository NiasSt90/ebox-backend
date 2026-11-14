package de.zero.ebox.legacy;

import static de.zero.ebox.db.legacy.Tables.ROLE;
import static de.zero.ebox.db.legacy.Tables.TOKENAUTH_TOKENS;
import static de.zero.ebox.db.legacy.Tables.USERS;
import static de.zero.ebox.db.legacy.Tables.USERS_ROLES;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Das Feld {@code user} in den Antworten von {@code user/login} und {@code connect} (Vertrag 4.1/4.2): Drupals
 * {@code user_load()} mit {@code token} aus tokenauth. Werte als Strings wie PHP sie aus Postgres liest.
 *
 * <p>Bewusst ohne {@code pass}, {@code mail}, {@code init} und {@code data} (Auth-Strategie, Zugriff verschärfen;
 * kein Client liest sie). Drupal entpackt {@code data} zusätzlich in eigene Felder, auch die entfallen.
 */
@Component
class DrupalNutzerobjekt {

	private static final Set<Field<?>> WEGLASSEN = Set.of(USERS.PASS, USERS.MAIL, USERS.INIT, USERS.DATA);

	private static final int RID_ANONYM = 1;

	private static final int RID_ANGEMELDET = 2;

	private final DSLContext dsl;

	DrupalNutzerobjekt(DSLContext dsl) {
		this.dsl = dsl;
	}

	/** {@code user_load(uid)}; uid 0 ergibt den anonymen Nutzer. */
	Map<String, @Nullable Object> laden(int uid) {
		Map<String, @Nullable Object> nutzer = new LinkedHashMap<>();
		Record zeile = dsl.selectFrom(USERS).where(USERS.UID.eq(uid)).fetchOne();
		if (zeile == null) {
			nutzer.put("uid", String.valueOf(uid));
		}
		else {
			for (Field<?> feld : USERS.fields()) {
				if (!WEGLASSEN.contains(feld)) {
					Object wert = zeile.get(feld);
					nutzer.put(feld.getName(), wert == null ? null : String.valueOf(wert));
				}
			}
		}
		Map<String, String> rollen = new LinkedHashMap<>();
		if (uid > 0) {
			rollen.put(String.valueOf(RID_ANGEMELDET), "authenticated user");
			List<Record> zuordnungen = List.copyOf(dsl.select(ROLE.RID, ROLE.NAME).from(ROLE)
					.join(USERS_ROLES).on(USERS_ROLES.RID.eq(ROLE.RID))
					.where(USERS_ROLES.UID.eq(uid)).orderBy(ROLE.RID).fetch());
			zuordnungen.forEach(r -> rollen.put(String.valueOf(r.get(ROLE.RID)), r.get(ROLE.NAME)));
		}
		else {
			rollen.put(String.valueOf(RID_ANONYM), "anonymous user");
		}
		nutzer.put("roles", rollen);
		// tokenauth_get_token(): db_result() liefert FALSE ohne Zeile
		String token = dsl.select(TOKENAUTH_TOKENS.TOKEN).from(TOKENAUTH_TOKENS).where(TOKENAUTH_TOKENS.UID.eq(uid))
				.fetchOne(TOKENAUTH_TOKENS.TOKEN);
		nutzer.put("token", token == null ? Boolean.FALSE : token);
		return nutzer;
	}
}
