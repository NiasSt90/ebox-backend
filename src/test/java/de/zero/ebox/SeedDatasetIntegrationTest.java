package de.zero.ebox;

import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_ARTIST_NODES;
import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_NODES;
import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_NODES_TRACKS;
import static de.zero.ebox.db.legacy.Tables.NODE;
import static de.zero.ebox.db.legacy.Tables.NODE_COMMENT_STATISTICS;
import static de.zero.ebox.db.legacy.Tables.NODE_REVISIONS;
import static de.zero.ebox.db.legacy.Tables.ROLE;
import static de.zero.ebox.db.legacy.Tables.TOKENAUTH_TOKENS;
import static de.zero.ebox.db.legacy.Tables.USERS;
import static de.zero.ebox.db.legacy.Tables.USERS_ROLES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.jooq.impl.DSL.any;
import static org.jooq.impl.DSL.selectOne;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Prüft die Kernaussagen des Seed-Datensatzes (src/test/resources/db/seed.sql), auf die sich
 * lokale Umgebung, Agenten und weitere Tests verlassen.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Import(SeededLegacyDatabaseTestConfiguration.class)
class SeedDatasetIntegrationTest {

	private static final Condition IS_SET = NODE.TYPE.eq("mischungxl");

	@Autowired
	DSLContext dsl;

	@Test
	void setsAktivDeaktiviertUndOhneTrack() {
		assertThat(dsl.fetchCount(NODE, IS_SET)).isEqualTo(20);
		assertThat(dsl.fetchCount(NODE, IS_SET.and(NODE.STATUS.eq(1)))).isEqualTo(19);
		assertThat(dsl.select(NODE.NID).from(NODE).where(IS_SET.and(NODE.STATUS.eq(0))).fetch(NODE.NID))
				.containsExactly(2020);

		List<Integer> ohneTrack = dsl.select(NODE.NID).from(NODE)
				.where(IS_SET.and(NODE.STATUS.eq(1)))
				.andNotExists(selectOne().from(MISCHUNGXL_NODES_TRACKS).where(MISCHUNGXL_NODES_TRACKS.NID.eq(NODE.NID)))
				.fetch(NODE.NID);
		assertThat(ohneTrack).containsExactly(2019);
	}

	@Test
	void importSetsGehoerenRssdlHochgeladeneDemUploader() {
		Map<String, Set<String>> eigentuemerJeTyp = dsl.select(MISCHUNGXL_NODES.MXLTYPE, USERS.NAME)
				.from(MISCHUNGXL_NODES)
				.join(NODE).on(NODE.NID.eq(MISCHUNGXL_NODES.NID))
				.join(USERS).on(USERS.UID.eq(NODE.UID))
				.fetchGroups(MISCHUNGXL_NODES.MXLTYPE, USERS.NAME)
				.entrySet().stream()
				.collect(Collectors.toMap(Map.Entry::getKey, e -> Set.copyOf(e.getValue())));

		assertThat(eigentuemerJeTyp).containsOnlyKeys("rss", "Webinterface");
		assertThat(eigentuemerJeTyp.get("rss")).containsExactly("rssdl");
		assertThat(eigentuemerJeTyp.get("Webinterface")).containsExactlyInAnyOrder("uploader", "madmin");
		assertThat(dsl.fetchCount(MISCHUNGXL_NODES, MISCHUNGXL_NODES.MXLTYPE.eq("rss"))).isEqualTo(14);
	}

	@Test
	void keinSetWirdVomMinutenCronNachbearbeitet() {
		assertThat(dsl.fetchCount(MISCHUNGXL_NODES, MISCHUNGXL_NODES.NEED_UPDATE.isDistinctFrom(false))).isZero();
	}

	@Test
	void rollenDerSeedNutzer() {
		Map<String, List<String>> rollen = dsl.select(USERS.NAME, ROLE.NAME)
				.from(USERS)
				.join(USERS_ROLES).on(USERS_ROLES.UID.eq(USERS.UID))
				.join(ROLE).on(ROLE.RID.eq(USERS_ROLES.RID))
				.fetchGroups(USERS.NAME, ROLE.NAME);

		assertThat(rollen).containsOnlyKeys("admin", "nutzer", "uploader", "madmin", "rssdl");
		assertThat(rollen.get("nutzer")).containsExactly("mischungxl");
		assertThat(rollen.get("uploader")).containsExactly("mischungxl");
		assertThat(rollen.get("madmin")).containsExactlyInAnyOrder("m-admin", "mischungxl");
		assertThat(rollen.get("rssdl")).containsExactlyInAnyOrder("m-admin", "mischungxl");
		assertThat(rollen.get("admin")).containsExactlyInAnyOrder("admin", "m-admin", "mischungxl");
	}

	@Test
	void devPasswoerterSindUngesalzenesMd5() {
		dsl.selectFrom(USERS).where(USERS.UID.gt(0)).forEach(user ->
				assertThat(user.getPass()).as("Passwort von %s", user.getName())
						.isEqualTo(md5Hex("dev-" + user.getName())));
	}

	@Test
	void tokenGehoertZumNutzer() {
		assertThat(dsl.select(USERS.NAME)
				.from(TOKENAUTH_TOKENS)
				.join(USERS).on(USERS.UID.eq(TOKENAUTH_TOKENS.UID))
				.where(TOKENAUTH_TOKENS.TOKEN.eq("devtokennutzer"))
				.fetchOne(USERS.NAME))
				.isEqualTo("nutzer");
		assertThat(dsl.fetchCount(TOKENAUTH_TOKENS)).isEqualTo(5);
	}

	@Test
	void artistZuordnungEinesSets() {
		List<String> artists = dsl.select(MISCHUNGXL_ARTIST_NODES.NAME)
				.from(MISCHUNGXL_NODES)
				.join(MISCHUNGXL_ARTIST_NODES).on(MISCHUNGXL_ARTIST_NODES.NID.eq(any(MISCHUNGXL_NODES.ARTISTNIDS)))
				.where(MISCHUNGXL_NODES.NID.eq(2004))
				.orderBy(MISCHUNGXL_ARTIST_NODES.NID)
				.fetch(MISCHUNGXL_ARTIST_NODES.NAME);

		assertThat(artists).containsExactly("nova kestrel", "ilka sommer");
	}

	@Test
	void zehnArtistsDavonEinerAufDerBlacklist() {
		assertThat(dsl.fetchCount(MISCHUNGXL_ARTIST_NODES)).isEqualTo(10);
		assertThat(dsl.select(MISCHUNGXL_ARTIST_NODES.NAME).from(MISCHUNGXL_ARTIST_NODES)
				.where(MISCHUNGXL_ARTIST_NODES.ARTISTTYPE.eq("blacklisted"))
				.fetch(MISCHUNGXL_ARTIST_NODES.NAME))
				.containsExactly("radio edit");
	}

	@Test
	void jedeNodeHatPassendeRevisionUndKommentarStatistik() {
		assertThat(dsl.fetchCount(NODE.leftJoin(NODE_REVISIONS)
				.on(NODE_REVISIONS.VID.eq(NODE.VID).and(NODE_REVISIONS.NID.eq(NODE.NID)).and(NODE_REVISIONS.TITLE.eq(NODE.TITLE))),
				NODE_REVISIONS.VID.isNull())).isZero();
		assertThat(dsl.fetchCount(NODE.leftJoin(NODE_COMMENT_STATISTICS).on(NODE_COMMENT_STATISTICS.NID.eq(NODE.NID)),
				NODE_COMMENT_STATISTICS.NID.isNull())).isZero();
		assertThat(dsl.fetchCount(NODE.leftJoin(MISCHUNGXL_NODES).on(MISCHUNGXL_NODES.NID.eq(NODE.NID)),
				IS_SET.and(MISCHUNGXL_NODES.NID.isNull()))).isZero();
	}

	private static String md5Hex(String value) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(value.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
