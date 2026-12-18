package de.zero.ebox.set;

import static org.assertj.core.api.Assertions.assertThat;

import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import de.zero.ebox.FakeArtistQuellen;
import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;

/** Block A mit eingeschaltetem Schalter; der Zeitplan ist aus ("-"), der Test ruft den Lauf selbst auf. */
@SpringBootTest(properties = { "ebox.jobs.setaufbereitung.enabled=true", "ebox.jobs.setaufbereitung.cron=-" })
@Import(SeededLegacyDatabaseTestConfiguration.class)
class SetAufbereitungJobIntegrationTest {

	static final FakeArtistQuellen QUELLEN = new FakeArtistQuellen();

	@DynamicPropertySource
	static void quellen(DynamicPropertyRegistry registry) {
		registry.add("ebox.artistquellen.deezer-url", QUELLEN::basis);
		registry.add("ebox.artistquellen.musicbrainz-url", QUELLEN::basis);
	}

	@Autowired
	SetAufbereitungJob job;

	@Autowired
	DSLContext dsl;

	@AfterEach
	void zuruecksetzen() {
		QUELLEN.zuruecksetzen();
		dsl.query("UPDATE mischungxl_nodes SET need_update = false, fulltitle = 'Velvet Orbit - Slow Motion Sunday 015' WHERE nid = 2007").execute();
		dsl.query("UPDATE mischungxl_nodes SET need_update = false, fulltitle = 'Oskar Brandt - Horizonte 077' WHERE nid = 2006").execute();
		dsl.query("UPDATE node SET title = 'velvet orbit - slow motion sunday 015' WHERE nid = 2007").execute();
		dsl.query("UPDATE node SET title = 'oskar brandt - horizonte 077' WHERE nid = 2006").execute();
		dsl.query("UPDATE mischungxl_nodes SET replacetitle = '${1008} - slow motion sunday 015', artistnids = '{1008}' WHERE nid = 2007").execute();
		dsl.query("UPDATE mischungxl_nodes SET replacetitle = '${1007} - horizonte 077', artistnids = '{1007}' WHERE nid = 2006").execute();
	}

	@Test
	void bereitetSetsMitNeedUpdateAufUndStelltOffeneZurueck() {
		// 2007: Titel mit bekanntem Artist; 2006: unbekannter Artist, Deezer gestört
		dsl.query("UPDATE mischungxl_nodes SET need_update = true, fulltitle = 'Quarzwerk - Slow Motion Sunday 016' WHERE nid = 2007").execute();
		dsl.query("UPDATE node SET title = 'quarzwerk - slow motion sunday 016' WHERE nid = 2007").execute();
		dsl.query("UPDATE mischungxl_nodes SET need_update = true, fulltitle = 'Kai Wellenreiter - Horizonte 078' WHERE nid = 2006").execute();
		dsl.query("UPDATE node SET title = 'kai wellenreiter - horizonte 078' WHERE nid = 2006").execute();
		QUELLEN.deezerGestoert(true);

		job.laufen();

		assertThat(dsl.resultQuery("SELECT need_update, artistnids::text, replacetitle FROM mischungxl_nodes WHERE nid = 2007")
				.fetchOne().intoList()).containsExactly(false, "{1006}", "${1006} - slow motion sunday 016");
		assertThat(dsl.resultQuery("SELECT need_update FROM mischungxl_nodes WHERE nid = 2006").fetchOne(0, Boolean.class))
				.as("Deezer gestört: bleibt vorgemerkt").isTrue();

		QUELLEN.deezerGestoert(false);
		QUELLEN.artist("Kai Wellenreiter", 500);
		job.laufen();
		assertThat(dsl.resultQuery("SELECT need_update FROM mischungxl_nodes WHERE nid = 2006").fetchOne(0, Boolean.class))
				.as("eine Stunde zurückgestellt").isTrue();
	}
}
