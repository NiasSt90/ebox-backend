package de.zero.ebox.set;

import static de.zero.ebox.db.legacy.Tables.NODE;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;
import de.zero.ebox.set.SetHerkunft.Herkunft;
import de.zero.ebox.set.SetSchreiber.NeuesSet;

@SpringBootTest
@Import(SeededLegacyDatabaseTestConfiguration.class)
class SetSchreiberIntegrationTest {

	@Autowired
	SetSchreiber schreiber;

	@Autowired
	SetHerkunft herkunft;

	@Autowired
	DSLContext dsl;

	@AfterEach
	void aufraeumen() {
		for (String tabelle : List.of("term_node", "node_comment_statistics", "node_revisions", "mischungxl_nodes")) {
			dsl.query("DELETE FROM " + tabelle + " WHERE nid > 2020").execute();
		}
		dsl.query("DELETE FROM node WHERE nid > 2020").execute();
		dsl.query("DELETE FROM ebox.set_herkunft").execute();
		dsl.query("UPDATE mischungxl_nodes SET need_update = false").execute();
	}

	static NeuesSet rssdl(String titel) {
		return new NeuesSet(titel, titel, null, List.of(), false, true, List.of(), "rss", "", 5, 0, Herkunft.IMPORT);
	}

	@Test
	void anlegenSchreibtAllePflichtTabellen() {
		int nid = schreiber.anlegen(rssdl("Nova Kestrel - Deep Session 042 (2025-11-30)"));

		Map<String, Object> node = dsl.resultQuery("SELECT type, language, title, uid, status, comment, promote, created = changed AS gleich FROM node WHERE nid = ?", nid).fetchOneMap();
		assertThat(node).containsEntry("type", "mischungxl").containsEntry("language", "de")
				.containsEntry("title", "nova kestrel - deep session 042").containsEntry("uid", 5).containsEntry("status", 0)
				.containsEntry("comment", 2).containsEntry("promote", 0).containsEntry("gleich", true);
		assertThat(dsl.resultQuery("SELECT r.title, r.uid, r.body, r.log, r.format FROM node_revisions r JOIN node n ON n.vid = r.vid WHERE n.nid = ?", nid)
				.fetchOne().intoList()).containsExactly("nova kestrel - deep session 042", 5, "", "", 0);
		Map<String, Object> mn = dsl.resultQuery("SELECT mxltype, fulltitle, replacetitle, artistnids::text AS artistnids, taxonomy_by_dj, artistdetection_disabled, need_update, tagged, setcreated FROM mischungxl_nodes WHERE nid = ?", nid).fetchOneMap();
		assertThat(mn).containsEntry("mxltype", "rss").containsEntry("fulltitle", "Nova Kestrel - Deep Session 042 (2025-11-30)")
				.containsEntry("replacetitle", "${1001} - deep session 042").containsEntry("artistnids", "{1001}")
				.containsEntry("taxonomy_by_dj", true).containsEntry("artistdetection_disabled", (short) 0)
				.containsEntry("need_update", false).containsEntry("tagged", false).containsEntry("setcreated", 1764457200);
		assertThat(dsl.resultQuery("SELECT tn.tid FROM term_node tn JOIN node n ON n.vid = tn.vid WHERE n.nid = ? ORDER BY 1", nid)
				.fetch(0, Integer.class)).containsExactly(20, 123);
		assertThat(dsl.resultQuery("SELECT comment_count, last_comment_uid FROM node_comment_statistics WHERE nid = ?", nid)
				.fetchOne().intoList()).containsExactly(0, 5);
		assertThat(herkunft.herkunft(nid)).contains(Herkunft.IMPORT);
		assertThat(herkunft.unfertig(nid)).isTrue();
		assertThat(dsl.fetchCount(dsl.selectFrom("url_alias").where("src = 'node/" + nid + "'"))).isZero();
	}

	@Test
	void veroeffentlichenBeendetUnfertig() {
		int nid = schreiber.anlegen(rssdl("Marlo Venn - Kellerfunk Podcast 113"));

		assertThat(schreiber.statusSetzen(nid, 1)).isTrue();

		assertThat(dsl.select(NODE.STATUS).from(NODE).where(NODE.NID.eq(nid)).fetchOne(NODE.STATUS)).isEqualTo(1);
		assertThat(herkunft.unfertig(nid)).isFalse();
		assertThat(schreiber.statusSetzen(1001, 0)).as("Artist ist kein Set").isFalse();
		assertThat(schreiber.statusSetzen(999999, 1)).isFalse();
	}

	@Test
	void neuAufbereitenWieNodeSave() {
		int nid = schreiber.anlegen(new NeuesSet("Irgendwer - Sommerfest", null, null, List.of(), false, false,
				List.of(117), "Webinterface", "", 3, 1, Herkunft.MANUELL));
		assertThat(dsl.resultQuery("SELECT artistnids::text FROM mischungxl_nodes WHERE nid = ?", nid).fetchOne(0, String.class))
				.isEqualTo("{}");
		// Titel enthält inzwischen einen bekannten Artist (wie nach Anlegen eines Artists)
		dsl.query("UPDATE node SET title = 'quarzwerk - sommerfest', changed = 0 WHERE nid = ?", nid).execute();
		dsl.query("UPDATE mischungxl_nodes SET fulltitle = 'Quarzwerk - Sommerfest', need_update = true WHERE nid = ?", nid).execute();

		SetAufbereitung.Ergebnis e = schreiber.neuAufbereiten(nid);

		assertThat(e.artistnids()).containsExactly(1006);
		Map<String, Object> mn = dsl.resultQuery("SELECT replacetitle, artistnids::text AS artistnids, need_update FROM mischungxl_nodes WHERE nid = ?", nid).fetchOneMap();
		assertThat(mn).containsEntry("replacetitle", "${1006} - sommerfest").containsEntry("artistnids", "{1006}")
				.containsEntry("need_update", false);
		assertThat(dsl.resultQuery("SELECT changed > 0 FROM node WHERE nid = ?", nid).fetchOne(0, Boolean.class)).isTrue();
		assertThat(dsl.resultQuery("SELECT tn.tid FROM term_node tn JOIN node n ON n.vid = tn.vid WHERE n.nid = ?", nid)
				.fetch(0, Integer.class)).as("Genres aus dem Formular bleiben ohne „Genres vom Artist“").containsExactly(117);
	}
}
