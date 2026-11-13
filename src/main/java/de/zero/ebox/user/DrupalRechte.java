package de.zero.ebox.user;

import static de.zero.ebox.db.legacy.Tables.PERMISSION;
import static de.zero.ebox.db.legacy.Tables.USERS_ROLES;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import org.jooq.DSLContext;
import org.springframework.stereotype.Service;

/** Drupal-Rechte eines Nutzers, wie {@code user_access($recht, $account)} in Drupal 6 sie prüft. */
@Service
public class DrupalRechte {

	/** Rolle „anonymous user“; uid 0 hat nur sie. */
	private static final int DRUPAL_ANONYMOUS_RID = 1;

	/** Rolle „authenticated user“, die jeder angemeldete Nutzer implizit hat. */
	private static final int DRUPAL_AUTHENTICATED_RID = 2;

	/** Drupals Superuser; {@code user_access()} gibt für ihn immer TRUE zurück. */
	private static final int DRUPAL_SUPERUSER_UID = 1;

	private final DSLContext dsl;

	public DrupalRechte(DSLContext dsl) {
		this.dsl = dsl;
	}

	public boolean hat(int uid, String recht) {
		if (uid == DRUPAL_SUPERUSER_UID) {
			return true;
		}
		List<Integer> rids = new ArrayList<>();
		if (uid == 0) {
			rids.add(DRUPAL_ANONYMOUS_RID);
		}
		else {
			rids.addAll(dsl.select(USERS_ROLES.RID).from(USERS_ROLES).where(USERS_ROLES.UID.eq(uid)).fetch(USERS_ROLES.RID));
			rids.add(DRUPAL_AUTHENTICATED_RID);
		}
		// permission.perm ist eine mit ", " getrennte Liste (user_access: explode(', ', $perm))
		return dsl.select(PERMISSION.PERM).from(PERMISSION).where(PERMISSION.RID.in(rids))
				.fetch(PERMISSION.PERM).stream()
				.filter(Objects::nonNull)
				.flatMap(perm -> Arrays.stream(perm.split(", ")))
				.anyMatch(recht::equals);
	}
}
