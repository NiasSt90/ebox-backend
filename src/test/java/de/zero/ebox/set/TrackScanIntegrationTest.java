package de.zero.ebox.set;

import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_NODES_TRACKS;
import static de.zero.ebox.db.legacy.Tables.NODE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.audio.mp3.MP3File;
import org.jaudiotagger.tag.FieldKey;
import org.jooq.DSLContext;
import org.jooq.Result;
import org.jooq.Record;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;
import de.zero.ebox.db.legacy.tables.records.MischungxlNodesTracksRecord;
import de.zero.ebox.set.TrackScan.Art;

/**
 * Track-Scan mit erzeugtem Test-Audio ({@code src/test/resources/audio}, ffmpeg 7.1: Sinus, mp3 CBR/VBR, m4a, flac, mp3
 * mit Tags, 26 min mp3 für ein Set) an Seed-Set 2019 ({@code ${1009} - circuit breaker 010}, Aufnahme 19.10.2026).
 */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
@Import(SeededLegacyDatabaseTestConfiguration.class)
class TrackScanIntegrationTest {

	static final Path STORAGE;

	static {
		try {
			STORAGE = Files.createTempDirectory("trackscan");
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	static final Path ROOT = STORAGE.resolve("root");

	static final Path FALLBACK = STORAGE.resolve("fallback");

	static final int NID = 2019;

	@DynamicPropertySource
	static void storage(DynamicPropertyRegistry registry) {
		registry.add("ebox.storage.root", ROOT::toString);
		registry.add("ebox.storage.readonly-fallback", FALLBACK::toString);
	}

	@Autowired
	TrackScan scan;

	@Autowired
	DSLContext dsl;

	Result<Record> tagsVorher;

	Integer changedVorher;

	@BeforeEach
	void merken() throws IOException {
		Files.createDirectories(ROOT);
		Files.createDirectories(FALLBACK);
		tagsVorher = dsl.resultQuery("SELECT tn.* FROM term_node tn JOIN node n ON n.vid = tn.vid WHERE n.nid = ?", NID).fetch();
		changedVorher = dsl.select(NODE.CHANGED).from(NODE).where(NODE.NID.eq(NID)).fetchOne(NODE.CHANGED);
	}

	@AfterEach
	void zuruecksetzen() throws IOException {
		dsl.deleteFrom(MISCHUNGXL_NODES_TRACKS).where(MISCHUNGXL_NODES_TRACKS.NID.eq(NID)).execute();
		dsl.query("DELETE FROM term_node tn USING node n WHERE n.vid = tn.vid AND n.nid = ?", NID).execute();
		for (Record r : tagsVorher) {
			dsl.query("INSERT INTO term_node (nid, vid, tid) VALUES (?, ?, ?)", r.get("nid"), r.get("vid"), r.get("tid")).execute();
		}
		dsl.update(NODE).set(NODE.CHANGED, changedVorher).where(NODE.NID.eq(NID)).execute();
		try (Stream<Path> alle = Files.walk(STORAGE)) {
			for (Path p : alle.sorted(Comparator.reverseOrder()).toList()) {
				if (!p.equals(STORAGE)) {
					Files.delete(p);
				}
			}
		}
	}

	@Test
	void setMitIdTagsUndDownloadnamen() throws Exception {
		Path datei = ablegen(ROOT, "lang.mp3", "Mitschnitt.mp3");

		TrackScan.Ergebnis ergebnis = scan.scannen(NID);

		assertThat(ergebnis.tracks()).isEqualTo(1);
		assertThat(ergebnis.art()).isEqualTo(Art.SET);
		assertThat(ergebnis.probleme()).isEmpty();
		MischungxlNodesTracksRecord t = tracks().getFirst();
		assertThat(t.getFilepathrelative()).isEqualTo("/2019/Mitschnitt.mp3");
		assertThat(t.getTitle()).isEqualTo("circuit breaker 010");
		assertThat(t.getArtists()).isEqualTo("mira solenne");
		assertThat(t.getDownloadfilename()).isEqualTo("mira solenne - circuit breaker 010 2026-10-19.mp3");
		assertThat(t.getMp3duration()).isBetween(1559, 1560);
		assertThat(t.getMp3bitrate()).isEqualTo(8);
		assertThat(t.getMp3frequency()).isEqualTo(8000);
		assertThat(t.getMp3mode()).isEqualTo("single channel");
		assertThat(t.getFilesize()).as("nach dem Schreiben der Tags").isEqualTo((int) Files.size(datei));
		assertThat(t.getFilemd5()).isEqualTo(md5(datei));
		assertThat(tags()).contains("set").doesNotContain("album", "single");

		MP3File mp3 = (MP3File) AudioFileIO.read(datei.toFile());
		assertThat(mp3.getID3v2Tag().getFirst(FieldKey.TITLE)).isEqualTo("circuit breaker 010");
		assertThat(mp3.getID3v2Tag().getFirst(FieldKey.ARTIST)).isEqualTo("mira solenne");
		assertThat(mp3.getID3v2Tag().getFirst(FieldKey.ALBUM)).isEqualTo("mira solenne - circuit breaker 010 2026-10-19");
		assertThat(mp3.getID3v2Tag().getFirst(FieldKey.YEAR)).isEqualTo("2026");
		assertThat(mp3.getID3v2Tag().getFirst(FieldKey.TRACK)).isEqualTo("1");
		assertThat(mp3.hasID3v1Tag()).isTrue();

		String md5 = md5(datei);
		scan.scannen(NID);
		assertThat(md5(datei)).as("Tags stimmen schon: Datei bleibt unverändert").isEqualTo(md5);
	}

	@Test
	void einzelneTracksAllerFormate() throws Exception {
		for (String name : List.of("cbr128.mp3", "vbr.mp3", "aac.m4a", "mono.flac", "tagged.mp3")) {
			ablegen(ROOT, name, name);
		}
		Files.writeString(ROOT.resolve("nodes/2019/notiz.txt"), "kein Audio");
		Files.writeString(ROOT.resolve("nodes/2019/.upload-123"), "läuft noch");
		String md5Vorher = md5(ROOT.resolve("nodes/2019/cbr128.mp3"));

		TrackScan.Ergebnis ergebnis = scan.scannen(NID);

		assertThat(ergebnis.art()).isEqualTo(Art.SINGLE);
		List<MischungxlNodesTracksRecord> t = tracks();
		assertThat(t).extracting(MischungxlNodesTracksRecord::getFilepathrelative).containsExactly(
				"/2019/aac.m4a", "/2019/cbr128.mp3", "/2019/mono.flac", "/2019/tagged.mp3", "/2019/vbr.mp3");
		assertThat(t).extracting(MischungxlNodesTracksRecord::getPos).containsExactly(1, 2, 3, 4, 5);
		assertThat(t.get(0).getMp3duration()).as("m4a: echte Dauer, nicht filesize/131072").isBetween(11, 12);
		assertThat(t.get(1).getMp3duration()).isBetween(11, 12);
		assertThat(t.get(1).getMp3bitrate()).isEqualTo(128);
		assertThat(t.get(1).getMp3frequency()).isEqualTo(44100);
		assertThat(t.get(2).getMp3duration()).isBetween(5, 6);
		assertThat(t.get(2).getMp3mode()).isEqualTo("single channel");
		assertThat(t.get(4).getMp3frequency()).isEqualTo(48000);
		assertThat((double) t.get(4).getMp3duration()).isCloseTo(12, within(1.0));
		assertThat(t.get(3).getTitle()).as("aus den Tags der Datei").isEqualTo("Ein Tracktitel");
		assertThat(t.get(3).getArtists()).isEqualTo("Track Artist");
		assertThat(t.get(1).getTitle()).as("ohne Tags: Dateiname").isEqualTo("cbr128.mp3");
		assertThat(t.get(1).getDownloadfilename()).isEqualTo("cbr128.mp3");
		assertThat(md5(ROOT.resolve("nodes/2019/cbr128.mp3"))).as("kein Set: keine Tags geschrieben").isEqualTo(md5Vorher);
		assertThat(tags()).contains("single").doesNotContain("set", "album");
	}

	@Test
	void ueberlagerungSchreibtNurInRoot() throws Exception {
		Path live = ablegen(FALLBACK, "lang.mp3", "live.mp3");
		String md5Live = md5(live);

		assertThat(scan.scannen(NID).art()).isEqualTo(Art.SET);

		assertThat(md5(live)).as("Live-Storage unberührt").isEqualTo(md5Live);
		Path kopie = ROOT.resolve("nodes/2019/live.mp3");
		assertThat(kopie).exists();
		assertThat(((MP3File) AudioFileIO.read(kopie.toFile())).getID3v2Tag().getFirst(FieldKey.TITLE))
				.isEqualTo("circuit breaker 010");
		assertThat(tracks().getFirst().getFilemd5()).isEqualTo(md5(kopie));
	}

	@Test
	void xingHeaderOhneFrameZahlDauerAusDerBitrate() throws Exception {
		// Stream-Mitschnitte: der Encoder schreibt den Xing-Header am Anfang, die Frame-Zahl wird nie nachgetragen (0);
		// jaudiotagger liefert dann Dauer 0. Nachgestellt mit cbr128.mp3: "Info" -> "Xing", Frame-Zahl 0.
		Path datei = ablegen(ROOT, "cbr128.mp3", "stream.mp3");
		byte[] b = Files.readAllBytes(datei);
		int i = new String(b, StandardCharsets.ISO_8859_1).indexOf("Info");
		System.arraycopy("Xing".getBytes(StandardCharsets.ISO_8859_1), 0, b, i, 4);
		java.util.Arrays.fill(b, i + 8, i + 12, (byte) 0);
		Files.write(datei, b);

		TrackScan.Ergebnis ergebnis = scan.scannen(NID);

		assertThat(ergebnis.probleme()).isEmpty();
		MischungxlNodesTracksRecord t = tracks().getFirst();
		assertThat(t.getMp3duration()).isBetween(11, 12);
		assertThat(t.getMp3bitrate()).isBetween(127, 128);
		assertThat(t.getMp3frequency()).isEqualTo(44100);
	}

	@Test
	void problemeStehenMitUrsacheImLog(CapturedOutput output) throws Exception {
		Files.createDirectories(ROOT.resolve("nodes/2019"));
		Files.write(ROOT.resolve("nodes/2019/kaputt.mp3"), new byte[4096]);

		TrackScan.Ergebnis ergebnis = scan.scannen(NID);

		assertThat(ergebnis.probleme()).singleElement().asString().startsWith("kaputt.mp3: nicht lesbar (");
		assertThat(output).contains("Track-Scan nid " + NID + ": 1 Tracks").contains(ergebnis.probleme().getFirst());
	}

	@Test
	void ohneDateienKeineTracks() {
		dsl.query("INSERT INTO mischungxl_nodes_tracks (nid, pos, filepathrelative, filesize, mp3duration, mp3frequency) "
				+ "VALUES (?, 1, '/2019/alt.mp3', 1, 1, 44100)", NID).execute();

		TrackScan.Ergebnis ergebnis = scan.scannen(NID);

		assertThat(ergebnis.tracks()).isZero();
		assertThat(ergebnis.art()).isEqualTo(Art.KEINE);
		assertThat(tracks()).isEmpty();
	}

	private List<MischungxlNodesTracksRecord> tracks() {
		return dsl.selectFrom(MISCHUNGXL_NODES_TRACKS).where(MISCHUNGXL_NODES_TRACKS.NID.eq(NID))
				.orderBy(MISCHUNGXL_NODES_TRACKS.POS).fetch();
	}

	private List<String> tags() {
		return dsl.resultQuery("""
				SELECT td.name FROM term_node tn JOIN node n ON n.vid = tn.vid JOIN term_data td USING (tid)
				 JOIN vocabulary v ON v.vid = td.vid WHERE n.nid = ? AND v.name = 'tags'""", NID).fetch(0, String.class);
	}

	private static Path ablegen(Path wurzel, String quelle, String name) throws IOException {
		Path ziel = Files.createDirectories(wurzel.resolve("nodes/2019")).resolve(name);
		try (InputStream in = TrackScanIntegrationTest.class.getResourceAsStream("/audio/" + quelle)) {
			Files.copy(in, ziel);
		}
		return ziel;
	}

	private static String md5(Path datei) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(Files.readAllBytes(datei)));
	}
}
