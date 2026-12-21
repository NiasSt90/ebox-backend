package de.zero.ebox.set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;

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
import de.zero.ebox.set.SetAufbereitung.Eingabe;
import de.zero.ebox.set.SetAufbereitung.Ergebnis;

/**
 * Erwartungen aus Drupals {@code mischungxl_node_preprocess} auf demselben Seed (Orakel-Skript im mischungxl-Container,
 * Last.fm blockiert, hier Deezer als Fake); Zeitzone Europe/Berlin wie Drupal.
 */
@SpringBootTest
@Import(SeededLegacyDatabaseTestConfiguration.class)
class SetAufbereitungIntegrationTest {

	static final FakeArtistQuellen QUELLEN = new FakeArtistQuellen();

	@DynamicPropertySource
	static void quellen(DynamicPropertyRegistry registry) {
		registry.add("ebox.artistquellen.deezer-url", QUELLEN::basis);
		registry.add("ebox.artistquellen.musicbrainz-url", QUELLEN::basis);
	}

	@Autowired
	SetAufbereitung aufbereitung;

	@Autowired
	DSLContext dsl;

	@AfterEach
	void aufraeumen() {
		QUELLEN.zuruecksetzen();
		dsl.query("DELETE FROM ebox.artist_quelle").execute();
		dsl.query("DELETE FROM node_revisions WHERE nid IN (SELECT nid FROM node WHERE type = 'mischungxlartist' AND nid > 2020)").execute();
		dsl.query("DELETE FROM node_comment_statistics WHERE nid IN (SELECT nid FROM node WHERE type = 'mischungxlartist' AND nid > 2020)").execute();
		dsl.query("DELETE FROM mischungxl_artist_nodes WHERE nid > 2020").execute();
		dsl.query("DELETE FROM node WHERE type = 'mischungxlartist' AND nid > 2020").execute();
		dsl.query("UPDATE mischungxl_nodes SET need_update = false").execute();
	}

	private static Eingabe neu(String titel) {
		return new Eingabe(titel, "", 0, null, List.of(), List.of(), false, true);
	}

	@Test
	void datumArtistUndGenres() {
		Ergebnis e = aufbereitung.aufbereiten(neu("Nova Kestrel - Deep Session 041 (12.03.2025)"));

		assertThat(e.titel()).isEqualTo("nova kestrel - deep session 041");
		assertThat(e.replacetitle()).isEqualTo("${1001} - deep session 041");
		assertThat(e.fulltitle()).isEqualTo("Nova Kestrel - Deep Session 041 (12.03.2025)");
		assertThat(e.setcreated()).as("3.12.2025 (m.d.Y ist jünger als d.m.Y), Mitternacht Berlin").isEqualTo(1764716400L);
		assertThat(e.artistnids()).containsExactly(1001);
		assertThat(e.genres()).containsExactlyInAnyOrder(123, 20);
		assertThat(e.artistErkennungOffen()).isFalse();
	}

	@Test
	void doppelteArtistsNurEinmal() {
		Ergebnis e = aufbereitung.aufbereiten(neu("Ilka Sommer b2b Nova Kestrel b2b Nova Kestrel - Hafenfest"));

		assertThat(e.titel()).isEqualTo("ilka sommer b2b nova kestrel - hafenfest");
		assertThat(e.replacetitle()).isEqualTo("${1004} b2b ${1001} - hafenfest");
		assertThat(e.artistnids()).as("Reihenfolge im Titel").containsExactly(1004, 1001);
		assertThat(e.genres()).containsExactlyInAnyOrder(123, 20, 117);
	}

	@Test
	void erwaehnteDjsAusDerTracklisteNicht() {
		Ergebnis e = aufbereitung.aufbereiten(neu("Nova Kestrel (Podcast) - December Selection (featuring Marlo Venn, Halden Frost)"));

		assertThat(e.artistnids()).containsExactly(1001);
		assertThat(e.replacetitle()).isEqualTo("${1001} (podcast) - december selection (featuring marlo venn, halden frost)");
		assertThat(e.titel()).isEqualTo("nova kestrel (podcast) - december selection (featuring marlo venn, halden frost)");
		assertThat(e.genres()).as("nur Genres des Haupt-DJs").containsExactlyInAnyOrder(123, 20);

		assertThat(aufbereitung.aufbereiten(neu("Nova Kestrel - Hafenfest with Marlo Venn")).artistnids()).containsExactly(1001, 1002);
		assertThat(aufbereitung.aufbereiten(neu("Deep Selection 12 - Marlo Venn")).artistnids()).as("ohne DJ vorn wie bisher")
				.containsExactly(1002);
	}

	@Test
	void unbekannterArtistOhneDeezerTreffer() {
		Ergebnis e = aufbereitung.aufbereiten(neu("Unbekannter Kuenstler - Live 2024-05-01"));

		assertThat(e.titel()).isEqualTo("unbekannter kuenstler - live");
		assertThat(e.replacetitle()).isEqualTo(e.titel());
		assertThat(e.setcreated()).isEqualTo(1714514400L);
		assertThat(e.artistnids()).isEmpty();
		assertThat(e.genres()).as("Genres vom Artist ohne Artist: keine").isEmpty();
		assertThat(e.neueArtists()).isEmpty();
	}

	@Test
	void bisherigeArtistsBleibenOhneTreffer() {
		Ergebnis e = aufbereitung.aufbereiten(
				new Eingabe("santiago Radio Edit - Mix", "", 0, null, List.of(), List.of(1003), false, false));

		assertThat(e.titel()).isEqualTo("radio edit - mix");
		assertThat(e.artistnids()).as("wie Drupal: alte Zuordnung bleibt stehen").containsExactly(1003);
		assertThat(e.genres()).isNull();
	}

	@Test
	void blacklistedArtistsFallenAuchOhneTrefferRaus() {
		Ergebnis nurBlacklisted = aufbereitung.aufbereiten(
				new Eingabe("irgendein titel - mix", "", 0, null, List.of(), List.of(1010), false, false));
		assertThat(nurBlacklisted.artistnids()).as("1010 radio edit ist blacklisted").isEmpty();

		Ergebnis gemischt = aufbereitung.aufbereiten(
				new Eingabe("irgendein titel - mix", "", 0, null, List.of(), List.of(1003, 1010), false, false));
		assertThat(gemischt.artistnids()).as("die übrigen bleiben wie bisher").containsExactly(1003);
	}

	@Test
	void artistsAusDemFormularBeiAbgeschalteterErkennung() {
		Ergebnis e = aufbereitung.aufbereiten(new Eingabe("irgendwas", "", 0, LocalDate.of(2024, 5, 1),
				List.of("marlo venn", " dj nova"), List.of(), true, false));

		assertThat(e.titel()).isEqualTo("irgendwas");
		assertThat(e.artistnids()).containsExactly(1002, 1001);
		assertThat(e.setcreated()).isEqualTo(1714514400L);
		assertThatThrownBy(() -> aufbereitung.aufbereiten(new Eingabe("x", "", 0, null, List.of("gibt es nicht"),
				List.of(), true, false))).isInstanceOf(UnbekannterArtistException.class);
	}

	@Test
	void neuerArtistNachDeezerTreffer() {
		long deezerId = QUELLEN.artist("Kai Wellenreiter", 500);

		Ergebnis e = aufbereitung.aufbereiten(neu("Kai Wellenreiter - Sommerset 2023-07-01"));

		assertThat(e.neueArtists()).hasSize(1);
		int nid = e.neueArtists().getFirst();
		assertThat(e.artistnids()).containsExactly(nid);
		assertThat(e.replacetitle()).isEqualTo("${" + nid + "} - sommerset");
		assertThat(e.titel()).isEqualTo("kai wellenreiter - sommerset");
		assertThat(dsl.resultQuery("SELECT n.title, n.uid, n.status, n.comment, an.artisttype, an.djid IS NOT NULL "
				+ "FROM node n JOIN mischungxl_artist_nodes an USING (nid) WHERE nid = ?", nid).fetchOne().intoList())
				.containsExactly("kai wellenreiter", 0, 1, 0, "normal", true);
		assertThat(dsl.resultQuery("SELECT deezer_id FROM ebox.artist_quelle WHERE nid = ?", nid).fetchOne(0, Long.class))
				.as("Deezer-ID gemerkt").isEqualTo(deezerId);
	}

	@Test
	void endungWirdVorDerSucheAbgeschnitten() {
		QUELLEN.artist("Kai Wellenreiter", 500);

		Ergebnis e = aufbereitung.aufbereiten(neu("Kai Wellenreiter Live - Sommerset"));

		assertThat(e.neueArtists()).hasSize(1);
		assertThat(dsl.resultQuery("SELECT title FROM node WHERE nid = ?", e.neueArtists().getFirst()).fetchOne(0, String.class))
				.isEqualTo("kai wellenreiter");
		assertThat(e.artistnids()).containsExactly(e.neueArtists().getFirst());
	}

	@Test
	void zuWenigFansWirdNichtAngelegt() {
		QUELLEN.artist("Kai Wellenreiter", 9);

		Ergebnis e = aufbereitung.aufbereiten(neu("Kai Wellenreiter - Sommerset"));

		assertThat(e.neueArtists()).isEmpty();
		assertThat(e.artistErkennungOffen()).isFalse();
	}


	@Test
	void deezerGestoertLaesstErkennungOffen() {
		QUELLEN.deezerGestoert(true);

		Ergebnis e = aufbereitung.aufbereiten(neu("Kai Wellenreiter - Sommerset"));

		assertThat(e.artistErkennungOffen()).isTrue();
		assertThat(e.neueArtists()).isEmpty();
	}

	@Test
	void unzulaessigerNameWirdNichtAngelegt() {
		QUELLEN.artist("Señor Kranich", 500);

		Ergebnis e = aufbereitung.aufbereiten(neu("Señor Kranich - Set"));

		assertThat(e.neueArtists()).as("„ñ“ steht nicht in REGEX_ARTISTNAME_GOOD (ä, ö, ü, ë, é schon)").isEmpty();
	}
}
