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

import de.zero.ebox.FakeLastFm;
import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;
import de.zero.ebox.set.SetAufbereitung.Eingabe;
import de.zero.ebox.set.SetAufbereitung.Ergebnis;

/**
 * Erwartungen aus Drupals {@code mischungxl_node_preprocess} auf demselben Seed (Orakel-Skript im mischungxl-Container,
 * Last.fm blockiert); Zeitzone Europe/Berlin wie Drupal.
 */
@SpringBootTest
@Import(SeededLegacyDatabaseTestConfiguration.class)
class SetAufbereitungIntegrationTest {

	static final FakeLastFm LASTFM = new FakeLastFm();

	@DynamicPropertySource
	static void lastFm(DynamicPropertyRegistry registry) {
		registry.add("ebox.lastfm.url", LASTFM::url);
		registry.add("ebox.lastfm.api-key", () -> "test-key");
	}

	@Autowired
	SetAufbereitung aufbereitung;

	@Autowired
	DSLContext dsl;

	@AfterEach
	void aufraeumen() {
		LASTFM.zuruecksetzen();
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
		assertThat(e.artistnids()).containsExactlyInAnyOrder(1001, 1004);
		assertThat(e.genres()).containsExactlyInAnyOrder(123, 20, 117);
	}

	@Test
	void unbekannterArtistOhneLastFmTreffer() {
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
	void neuerArtistNachLastFmTreffer() {
		LASTFM.artist("Kai Wellenreiter");

		Ergebnis e = aufbereitung.aufbereiten(neu("Kai Wellenreiter - Sommerset 2023-07-01"));

		assertThat(e.neueArtists()).hasSize(1);
		int nid = e.neueArtists().getFirst();
		assertThat(e.artistnids()).containsExactly(nid);
		assertThat(e.replacetitle()).isEqualTo("${" + nid + "} - sommerset");
		assertThat(e.titel()).isEqualTo("kai wellenreiter - sommerset");
		assertThat(dsl.resultQuery("SELECT n.title, n.uid, n.status, n.comment, an.artisttype, an.djid IS NOT NULL "
				+ "FROM node n JOIN mischungxl_artist_nodes an USING (nid) WHERE nid = ?", nid).fetchOne().intoList())
				.containsExactly("kai wellenreiter", 0, 1, 0, "normal", true);
	}

	@Test
	void lastFmGestoertLaesstErkennungOffen() {
		LASTFM.gestoert(true);

		Ergebnis e = aufbereitung.aufbereiten(neu("Kai Wellenreiter - Sommerset"));

		assertThat(e.artistErkennungOffen()).isTrue();
		assertThat(e.neueArtists()).isEmpty();
	}

	@Test
	void ohneLastFmZugangBleibtNichtsOffen() {
		LASTFM.artist("Kai Wellenreiter");
		LASTFM.proErforderlich(true);

		Ergebnis e = aufbereitung.aufbereiten(neu("Kai Wellenreiter - Sommerset"));

		assertThat(e.artistErkennungOffen()).as("wie ohne API-Key: sonst bleibt need_update für immer stehen").isFalse();
		assertThat(e.neueArtists()).isEmpty();
	}

	@Test
	void unzulaessigerNameWirdNichtAngelegt() {
		LASTFM.artist("Señor Kranich");

		Ergebnis e = aufbereitung.aufbereiten(neu("Señor Kranich - Set"));

		assertThat(e.neueArtists()).as("„ñ“ steht nicht in REGEX_ARTISTNAME_GOOD (ä, ö, ü, ë, é schon)").isEmpty();
	}
}
