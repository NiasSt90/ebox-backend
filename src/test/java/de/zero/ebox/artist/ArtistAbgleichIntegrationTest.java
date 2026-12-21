package de.zero.ebox.artist;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Block B für Artist 1006 (quarzwerk, an Set 2005) gegen Fake-Deezer und Fake-MusicBrainz. */
@SpringBootTest(properties = "ebox.drupal.base-url=https://www.dj-junkies.de")
@Import(SeededLegacyDatabaseTestConfiguration.class)
class ArtistAbgleichIntegrationTest {

	static final FakeArtistQuellen QUELLEN = new FakeArtistQuellen();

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
		registry.add("ebox.artistquellen.deezer-url", QUELLEN::basis);
		registry.add("ebox.artistquellen.musicbrainz-url", QUELLEN::basis);
		registry.add("ebox.artistquellen.musicbrainz-abstand", () -> "0ms");
		registry.add("ebox.storage.root", STORAGE::toString);
	}

	@Autowired
	ArtistAbgleich abgleich;

	@Autowired
	DSLContext dsl;

	@AfterEach
	void zuruecksetzen() {
		QUELLEN.zuruecksetzen();
		dsl.query("DELETE FROM ebox.artist_quelle").execute();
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
		long deezerId = QUELLEN.artist("Quarzwerk", 500);
		QUELLEN.genres("Quarzwerk", "techno", "minimal");
		QUELLEN.artist("Nova Kestrel", 2000);
		QUELLEN.artist("Ganz Neue Crew", 50);
		QUELLEN.artist("Zu Wenig Fans", 3);
		QUELLEN.artist("Radio", 4_000_000);
		QUELLEN.ohneBild(QUELLEN.artist("Ohne Bild Crew", 5000));
		QUELLEN.verwandte("Quarzwerk", "Nova Kestrel", "Ganz Neue Crew", "Zu Wenig Fans", "Radio", "Ohne Bild Crew");

		assertThat(abgleich.abgleichen(1006)).isEqualTo(ArtistAbgleich.Ergebnis.ABGEGLICHEN);

		var a = dsl.resultQuery("SELECT * FROM mischungxl_artist_nodes WHERE nid = 1006").fetchOneMap();
		JsonNode info = JsonMapper.builder().build().readTree((String) a.get("lastfm_artistinfo"));
		assertThat(info.path("name").asString()).as("Last.fm-Format bleibt: name, image[]").isEqualTo("Quarzwerk");
		assertThat(info.path("image").findValuesAsString("#text")).containsExactly(
				"https://www.dj-junkies.de/artist/1006/1000x1000-000000-80-0-0.jpg",
				"https://www.dj-junkies.de/artist/1006/500x500-000000-80-0-0.jpg",
				"https://www.dj-junkies.de/artist/1006/250x250-000000-80-0-0.jpg",
				"https://www.dj-junkies.de/artist/1006/56x56-000000-80-0-0.jpg");
		assertThat(info.path("image").findValuesAsString("size")).containsExactly("mega", "extralarge", "large", "small");
		assertThat(STORAGE.resolve("artistnodes/1006/56x56-000000-80-0-0.jpg")).exists();
		assertThat(a).containsEntry("lastfm_img_local", true).containsEntry("lastfm_artistname", "Quarzwerk")
				.containsEntry("lastfm_errorcount", (short) 0);
		assertThat((Integer) a.get("lastfm_nexttry")).isGreaterThan((int) Instant.now().getEpochSecond() + 119 * 86400);
		assertThat(dsl.resultQuery("""
				SELECT td.name FROM term_node tn JOIN term_data td USING (tid) WHERE tn.nid = 1006 ORDER BY 1""")
				.fetch(0, String.class)).as("Genres von MusicBrainz").contains("techno", "minimal");
		assertThat(dsl.resultQuery("""
				SELECT n.title || ' ' || t.match FROM mischungxl_term_artist_artist t JOIN node n ON n.nid = t.nid_dst
				 WHERE t.nid_src = 1006 ORDER BY t.match DESC""").fetch(0, String.class))
				.as("Ähnlichkeit aus dem Rang; zu wenig Fans, Stoppliste und ohne Bild werden nicht angelegt")
				.containsExactly("nova kestrel 1", "ganz neue crew 0.95");
		var quelle = dsl.resultQuery("SELECT deezer_id, mbid FROM ebox.artist_quelle WHERE nid = 1006").fetchOne();
		assertThat(quelle.get(0, Long.class)).isEqualTo(deezerId);
		assertThat(quelle.get(1, String.class)).isNotBlank();
		assertThat(dsl.fetchExists(dsl.selectOne().from("ebox.artist_quelle aq JOIN node n ON n.nid = aq.nid")
				.where("n.title = 'ganz neue crew' AND aq.deezer_id IS NOT NULL"))).as("neuer Artist mit Deezer-ID").isTrue();
	}

	@Test
	void aehnlicheOhneSetsBekommenIhrBild() throws IOException {
		QUELLEN.artist("Quarzwerk", 500);
		QUELLEN.artist("Ganz Neue Crew", 50);
		QUELLEN.verwandte("Quarzwerk", "Ganz Neue Crew");

		assertThat(abgleich.abgleichen(1006)).isEqualTo(ArtistAbgleich.Ergebnis.ABGEGLICHEN);

		var neu = dsl.resultQuery("""
				SELECT an.* FROM mischungxl_artist_nodes an JOIN node n ON n.nid = an.nid WHERE n.title = 'ganz neue crew'""")
				.fetchOneMap();
		int nid = (Integer) neu.get("nid");
		assertThat(neu).as("Bild ja, eigener Abgleich bleibt fällig").containsEntry("lastfm_img_local", true)
				.containsEntry("lastfm_artistname", "Ganz Neue Crew").containsEntry("lastfm_nexttry", 0)
				.containsEntry("lastfm_artistinfo_timestamp", 0);
		assertThat(STORAGE.resolve("artistnodes/" + nid + "/1000x1000-000000-80-0-0.jpg")).exists();
		assertThat(JsonMapper.builder().build().readTree((String) neu.get("lastfm_artistinfo")).path("image")
				.findValuesAsString("#text")).contains("https://www.dj-junkies.de/artist/" + nid + "/56x56-000000-80-0-0.jpg");
		int bilderVorher = QUELLEN.anfragen("bild");

		dsl.query("UPDATE mischungxl_artist_nodes SET lastfm_nexttry = 0 WHERE nid = 1006").execute();
		assertThat(abgleich.abgleichen(1006)).isEqualTo(ArtistAbgleich.Ergebnis.ABGEGLICHEN);
		assertThat(QUELLEN.anfragen("bild")).as("schon lokal: nicht noch einmal").isEqualTo(bilderVorher);
	}

	@Test
	void ohneVerwendbareAehnlicheBleibtDieBisherigeListe() {
		dsl.query("INSERT INTO mischungxl_term_artist_artist (nid_src, nid_dst, match, last_update) VALUES (1006, 1002, 0.66, 1) ON CONFLICT DO NOTHING").execute();
		QUELLEN.artist("Quarzwerk", 500);
		QUELLEN.artist("Zu Wenig Fans", 3);

		assertThat(abgleich.abgleichen(1006)).as("Deezer ohne related").isEqualTo(ArtistAbgleich.Ergebnis.ABGEGLICHEN);
		QUELLEN.verwandte("Quarzwerk", "Zu Wenig Fans");
		dsl.query("UPDATE mischungxl_artist_nodes SET lastfm_nexttry = 0 WHERE nid = 1006").execute();
		assertThat(abgleich.abgleichen(1006)).as("nur nicht anlegbare").isEqualTo(ArtistAbgleich.Ergebnis.ABGEGLICHEN);

		assertThat(dsl.resultQuery("SELECT nid_dst FROM mischungxl_term_artist_artist WHERE nid_src = 1006").fetch(0, Integer.class))
				.containsExactly(1002);
	}

	@Test
	void gemerkteDeezerIdStattSucheUndBioBleibt() {
		QUELLEN.artist("Quarzwerk", 500);
		dsl.query("UPDATE mischungxl_artist_nodes SET lastfm_artistinfo = ? WHERE nid = 1006",
				"{\"name\":\"Quarzwerk\",\"bio\":{\"summary\":\"Alte Bio von Last.fm\"},\"image\":[]}").execute();
		abgleich.abgleichen(1006);
		int suchen = QUELLEN.anfragen("suche");

		abgleich.abgleichen(1006);

		assertThat(QUELLEN.anfragen("suche")).as("zweiter Abgleich über die gemerkte ID").isEqualTo(suchen);
		assertThat(QUELLEN.anfragen("artist")).isEqualTo(1);
		String info = dsl.resultQuery("SELECT lastfm_artistinfo FROM mischungxl_artist_nodes WHERE nid = 1006").fetchOne(0, String.class);
		assertThat(JsonMapper.builder().build().readTree(info).path("bio").path("summary").asString())
				.isEqualTo("Alte Bio von Last.fm");
	}

	@Test
	void leereBilderWerdenNeuGeholtUndNichtGespeichert() throws IOException {
		Path verzeichnis = Files.createDirectories(STORAGE.resolve("artistnodes/1006"));
		Files.write(verzeichnis.resolve("500x500-000000-80-0-0.jpg"), new byte[0]);
		Files.write(verzeichnis.resolve("250x250-000000-80-0-0.jpg"), new byte[0]);
		QUELLEN.artist("Quarzwerk", 500);
		QUELLEN.leeresBild("250x250-000000-80-0-0.jpg");

		abgleich.abgleichen(1006);

		assertThat(verzeichnis.resolve("500x500-000000-80-0-0.jpg")).as("leere Datei gilt als fehlend").isNotEmptyFile();
		assertThat(verzeichnis.resolve("250x250-000000-80-0-0.jpg")).as("leere Antwort wird nicht gespeichert").doesNotExist();
		String info = dsl.resultQuery("SELECT lastfm_artistinfo FROM mischungxl_artist_nodes WHERE nid = 1006").fetchOne(0, String.class);
		assertThat(JsonMapper.builder().build().readTree(info).path("image").findValuesAsString("#text"))
				.noneMatch(url -> url.endsWith("/250x250-000000-80-0-0.jpg")).hasSize(3);
	}

	@Test
	void bestehendeGenresBleibenOhneMusicBrainz() {
		QUELLEN.artist("Quarzwerk", 500);
		QUELLEN.genres("Quarzwerk", "trance");

		abgleich.abgleichen(1006);

		assertThat(dsl.resultQuery("SELECT tid FROM term_node WHERE nid = 1006").fetch(0, Integer.class)).containsExactly(118);
		assertThat(QUELLEN.anfragen("musicbrainz-suche")).isZero();
	}

	@Test
	void musicBrainzGestoertOhneGenresAberAbgeglichen() {
		dsl.query("DELETE FROM term_node WHERE nid = 1006").execute();
		QUELLEN.artist("Quarzwerk", 500);
		QUELLEN.musicbrainzGestoert(true);

		assertThat(abgleich.abgleichen(1006)).isEqualTo(ArtistAbgleich.Ergebnis.ABGEGLICHEN);
		assertThat(dsl.resultQuery("SELECT count(*) FROM term_node WHERE nid = 1006").fetchOne(0, Integer.class)).isZero();
	}

	@Test
	void stoerungUndNichtGefunden() {
		QUELLEN.deezerGestoert(true);
		assertThat(abgleich.abgleichen(1006)).isEqualTo(ArtistAbgleich.Ergebnis.GESTOERT);
		var a = dsl.resultQuery("SELECT lastfm_errorcount, lastfm_nexttry FROM mischungxl_artist_nodes WHERE nid = 1006").fetchOne();
		assertThat(a.get(0, Integer.class)).isEqualTo(1);
		assertThat(a.get(1, Integer.class)).isBetween((int) Instant.now().getEpochSecond() + 3500,
				(int) Instant.now().getEpochSecond() + 3700);

		QUELLEN.deezerGestoert(false);
		assertThat(abgleich.abgleichen(1006)).as("Deezer kennt quarzwerk nicht").isEqualTo(ArtistAbgleich.Ergebnis.NICHT_GEFUNDEN);
		assertThat(dsl.resultQuery("SELECT lastfm_errorcount FROM mischungxl_artist_nodes WHERE nid = 1006").fetchOne(0, Integer.class))
				.isEqualTo(2);
	}
}
