package de.zero.ebox.artist;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;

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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Block B für Artist 1006 (quarzwerk, an Set 2005) gegen Fake-Last.fm und Fake-Deezer. */
@SpringBootTest(properties = "ebox.drupal.base-url=https://www.dj-junkies.de")
@Import(SeededLegacyDatabaseTestConfiguration.class)
class ArtistAbgleichIntegrationTest {

	static final FakeLastFm LASTFM = new FakeLastFm();

	static final Path STORAGE;

	static {
		try {
			STORAGE = Files.createTempDirectory("abgleich");
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	@DynamicPropertySource
	static void konfiguration(DynamicPropertyRegistry registry) {
		registry.add("ebox.lastfm.url", LASTFM::url);
		registry.add("ebox.lastfm.api-key", () -> "test-key");
		registry.add("ebox.deezer.url", LASTFM::basis);
		registry.add("ebox.storage.root", STORAGE::toString);
	}

	@Autowired
	ArtistAbgleich abgleich;

	@Autowired
	DSLContext dsl;

	@AfterEach
	void zuruecksetzen() {
		LASTFM.zuruecksetzen();
		dsl.query("DELETE FROM mischungxl_term_artist_artist WHERE nid_src = 1006 OR nid_dst > 2020").execute();
		dsl.query("DELETE FROM node_comment_statistics WHERE nid > 2020").execute();
		dsl.query("DELETE FROM node_revisions WHERE nid > 2020").execute();
		dsl.query("DELETE FROM mischungxl_artist_nodes WHERE nid > 2020").execute();
		dsl.query("DELETE FROM node WHERE nid > 2020").execute();
		dsl.query("DELETE FROM term_node WHERE nid = 1006").execute();
		dsl.query("INSERT INTO term_node (nid, vid, tid) VALUES (1006, 1006, 118)").execute();
		dsl.query("""
				UPDATE mischungxl_artist_nodes SET lastfm_nexttry = 2000000000, lastfm_errorcount = 0, lastfm_artistinfo = '',
				       lastfm_artistname = '', lastfm_img_local = false WHERE nid = 1006""").execute();
		dsl.query("UPDATE mischungxl_nodes SET need_update = false").execute();
	}

	@Test
	void faelligNurMitAktivenSetsUndAbgelaufenemTermin() {
		assertThat(abgleich.faellige(100)).doesNotContain(1006);
		dsl.query("UPDATE mischungxl_artist_nodes SET lastfm_nexttry = 0 WHERE nid = 1006").execute();
		assertThat(abgleich.faellige(100)).contains(1006);
	}

	@Test
	void abgleichMitBildernGenresUndAehnlichen() throws IOException {
		dsl.query("DELETE FROM term_node WHERE nid = 1006").execute();
		LASTFM.artist("Quarzwerk", "Techno", "Minimal");
		LASTFM.aehnliche("quarzwerk", Map.of("Nova Kestrel", 0.8, "Ganz Neue Crew", 0.6, "Zu Fern", 0.3));

		assertThat(abgleich.abgleichen(1006)).isEqualTo(ArtistAbgleich.Ergebnis.ABGEGLICHEN);

		var a = dsl.resultQuery("SELECT * FROM mischungxl_artist_nodes WHERE nid = 1006").fetchOneMap();
		JsonNode info = JsonMapper.builder().build().readTree((String) a.get("lastfm_artistinfo"));
		assertThat(info.path("image").findValuesAsString("#text")).containsExactly(
				"https://www.dj-junkies.de/artist/1006/1000x1000-000000-80-0-0.jpg",
				"https://www.dj-junkies.de/artist/1006/500x500-000000-80-0-0.jpg",
				"https://www.dj-junkies.de/artist/1006/250x250-000000-80-0-0.jpg",
				"https://www.dj-junkies.de/artist/1006/56x56-000000-80-0-0.jpg");
		assertThat(STORAGE.resolve("artistnodes/1006/56x56-000000-80-0-0.jpg")).exists();
		assertThat(a).containsEntry("lastfm_img_local", true).containsEntry("lastfm_artistname", "Quarzwerk")
				.containsEntry("lastfm_errorcount", (short) 0);
		assertThat((Integer) a.get("lastfm_nexttry")).isGreaterThan((int) Instant.now().getEpochSecond() + 119 * 86400);
		assertThat(dsl.resultQuery("""
				SELECT td.name FROM term_node tn JOIN term_data td USING (tid) WHERE tn.nid = 1006 ORDER BY 1""")
				.fetch(0, String.class)).as("Genres aus den Tags").contains("techno", "minimal");
		assertThat(dsl.resultQuery("""
				SELECT n.title FROM mischungxl_term_artist_artist t JOIN node n ON n.nid = t.nid_dst WHERE t.nid_src = 1006 ORDER BY 1""")
				.fetch(0, String.class)).containsExactly("ganz neue crew", "nova kestrel");
	}

	@Test
	void leereBilderWerdenNeuGeholtUndNichtGespeichert() throws IOException {
		Path verzeichnis = Files.createDirectories(STORAGE.resolve("artistnodes/1006"));
		Files.write(verzeichnis.resolve("500x500-000000-80-0-0.jpg"), new byte[0]);
		Files.write(verzeichnis.resolve("250x250-000000-80-0-0.jpg"), new byte[0]);
		LASTFM.artist("Quarzwerk");
		LASTFM.aehnliche("quarzwerk", Map.of());
		LASTFM.leeresBild("250x250-000000-80-0-0.jpg");

		abgleich.abgleichen(1006);

		assertThat(verzeichnis.resolve("500x500-000000-80-0-0.jpg")).as("leere Datei gilt als fehlend").isNotEmptyFile();
		assertThat(verzeichnis.resolve("250x250-000000-80-0-0.jpg")).as("leere Antwort wird nicht gespeichert").doesNotExist();
		String info = dsl.resultQuery("SELECT lastfm_artistinfo FROM mischungxl_artist_nodes WHERE nid = 1006").fetchOne(0, String.class);
		assertThat(JsonMapper.builder().build().readTree(info).path("image").findValuesAsString("#text"))
				.noneMatch(url -> url.endsWith("/250x250-000000-80-0-0.jpg")).hasSize(3);
	}

	@Test
	void ohneLastFmZugangNurDeezerBilderOhneFehlerzaehlung() throws IOException {
		LASTFM.artist("Quarzwerk");
		LASTFM.proErforderlich(true);
		dsl.query("UPDATE mischungxl_artist_nodes SET lastfm_errorcount = 2, lastfm_artistname = 'Quarzwerk' WHERE nid = 1006").execute();

		assertThat(abgleich.abgleichen(1006)).isEqualTo(ArtistAbgleich.Ergebnis.OHNE_LASTFM);

		var a = dsl.resultQuery("SELECT * FROM mischungxl_artist_nodes WHERE nid = 1006").fetchOneMap();
		assertThat(a).as("Fehlerzahl bleibt, kein Störungs-Takt").containsEntry("lastfm_errorcount", (short) 2)
				.containsEntry("lastfm_img_local", true).containsEntry("lastfm_artistname", "Quarzwerk");
		assertThat((Integer) a.get("lastfm_nexttry")).isGreaterThan((int) Instant.now().getEpochSecond() + 119 * 86400);
		JsonNode info = JsonMapper.builder().build().readTree((String) a.get("lastfm_artistinfo"));
		assertThat(info.path("image").findValuesAsString("#text")).hasSize(4)
				.allMatch(url -> url.startsWith("https://www.dj-junkies.de/artist/1006/"));
		assertThat(STORAGE.resolve("artistnodes/1006/56x56-000000-80-0-0.jpg")).isNotEmptyFile();
	}

	@Test
	void bestehendeGenresBleiben() {
		LASTFM.artist("Quarzwerk", "Trance");
		LASTFM.aehnliche("quarzwerk", Map.of());

		abgleich.abgleichen(1006);

		assertThat(dsl.resultQuery("SELECT tid FROM term_node WHERE nid = 1006").fetch(0, Integer.class)).containsExactly(118);
	}

	@Test
	void stoerungUndNichtGefunden() {
		LASTFM.gestoert(true);
		assertThat(abgleich.abgleichen(1006)).isEqualTo(ArtistAbgleich.Ergebnis.GESTOERT);
		var a = dsl.resultQuery("SELECT lastfm_errorcount, lastfm_nexttry FROM mischungxl_artist_nodes WHERE nid = 1006").fetchOne();
		assertThat(a.get(0, Integer.class)).isEqualTo(1);
		assertThat(a.get(1, Integer.class)).isBetween((int) Instant.now().getEpochSecond() + 3500,
				(int) Instant.now().getEpochSecond() + 3700);

		LASTFM.gestoert(false);
		assertThat(abgleich.abgleichen(1006)).as("Last.fm kennt quarzwerk nicht").isEqualTo(ArtistAbgleich.Ergebnis.NICHT_GEFUNDEN);
		assertThat(dsl.resultQuery("SELECT lastfm_errorcount FROM mischungxl_artist_nodes WHERE nid = 1006").fetchOne(0, Integer.class))
				.isEqualTo(2);
	}
}
