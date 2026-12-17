package de.zero.ebox.set;

import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_NODES;
import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_NODES_TRACKS;
import static de.zero.ebox.db.legacy.Tables.NODE;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.audio.AudioHeader;
import org.jaudiotagger.audio.exceptions.InvalidAudioFrameException;
import org.jaudiotagger.audio.mp3.MP3AudioHeader;
import org.jaudiotagger.audio.mp3.MP3File;
import org.jaudiotagger.audio.mp3.MPEGFrameHeader;
import org.jaudiotagger.tag.FieldKey;
import org.jaudiotagger.tag.Tag;
import org.jaudiotagger.tag.id3.ID3v11Tag;
import org.jaudiotagger.tag.id3.ID3v23Tag;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import de.zero.ebox.media.Storage;
import de.zero.ebox.media.Storage.Bereich;
import de.zero.ebox.node.PhpText;

/**
 * Track-Scan: liest die Audiodateien eines Sets ein, schreibt bei Sets ID3-Tags aus den Set-Daten in die mp3-Dateien
 * und speichert die Tracks ({@code mischungxl_nodes_tracks}) samt Tags set/album/single – Nachbau von Drupals
 * {@code TrackinfoManager::update_from_filesystem()} mit behobenen Fehlern (E6-Spec, Entscheidung 6):
 * <ul>
 * <li>Dauer, Bitrate, Abtastrate und Modus liest jaudiotagger für alle Formate (Drupal: eigener mp3-Parser, bei m4a/flac
 * eine Schätzung, die achtmal zu kurz ist).</li>
 * <li>Ob es ein Set ist, wird auf allen Tracks entschieden, bevor Titel, Downloadnamen und Tags entstehen (Drupal:
 * ID3 vor dem Einlesen, also nie geschrieben; Titel je nach Position mit halben Daten).</li>
 * <li>Größe und md5 gelten für die Datei nach dem Schreiben der Tags.</li>
 * </ul>
 */
@Service
public class TrackScan {

	/** Ergebnis: Anzahl Tracks und Probleme je Datei (Datei trotzdem übernommen, Dauer dann geschätzt). */
	public record Ergebnis(int tracks, Art art, List<String> probleme) {
	}

	/** Einordnung nach Anzahl und mittlerer Länge der Tracks ({@code constants.php}). */
	public enum Art {
		SET, ALBUM, SINGLE, KEINE
	}

	static final Pattern AUDIO = Pattern.compile("(?i)^.*\\.(mp3|mp4|m4a|aac|flac|wav)$");

	private static final int MIN_MITTEL_SET = 25 * 60;

	private static final int MAX_TRACKS_SET = 3;

	private static final int MIN_TRACKS_ALBUM = 7;

	private static final int MAX_MITTEL_ALBUM = 10 * 60;

	/** Schätzung ohne lesbaren Header: 128 kbit/s = 16 000 Byte/s (Drupal teilte durch 131 072). */
	private static final double BYTE_JE_SEKUNDE_GESCHAETZT = 16_000;

	private static final Pattern ERSTER_ARTIST = Pattern.compile("^\\$\\{[0-9]+\\}(.*)$", Pattern.UNIX_LINES);

	private static final Pattern PLATZHALTER = Pattern.compile("\\$\\{[0-9]+\\}");

	private static final Pattern ENDUNG = Pattern.compile("\\.[^.]+$");

	/** ID3-Genre nach Priorität ({@code getHighestRatedGenre}). */
	private static final Map<String, String> GENRE_PRIORITAET = genrePrioritaet();

	private static final Logger log = LoggerFactory.getLogger(TrackScan.class);

	private final DSLContext dsl;

	private final Storage storage;

	private final SetProperties properties;

	private final DrupalVariablen variablen;

	public TrackScan(DSLContext dsl, Storage storage, SetProperties properties, DrupalVariablen variablen) {
		this.dsl = dsl;
		this.storage = storage;
		this.properties = properties;
		this.variablen = variablen;
	}

	private record SetDaten(String titel, String fulltitle, String replacetitle, long datum,
			Map<Integer, String> artists, List<String> genres) {
	}

	private record Audio(double dauer, int bitrate, int frequenz, String modus, String tagTitel, List<String> tagArtists,
			@Nullable String problem) {
	}

	private record Track(String name, int pos, Audio audio) {
	}

	/**
	 * Scannt das Set neu. Schreibt ID3-Tags (nur bei Sets, nur mp3, nur bei Änderung) und dafür bei Überlagerung erst
	 * in die schreibbare Wurzel.
	 *
	 * @throws IllegalArgumentException wenn es das Set nicht gibt
	 */
	@Transactional
	public Ergebnis scannen(int nid) {
		SetDaten set = setDaten(nid);
		List<Track> tracks = new ArrayList<>();
		int pos = 1;
		for (Path datei : storage.dateien(Bereich.SET, nid)) {
			String name = datei.getFileName().toString();
			if (AUDIO.matcher(name).matches()) {
				tracks.add(new Track(name, pos++, lesen(datei)));
			}
		}
		Art art = art(tracks);
		String datum = LocalDate.ofInstant(Instant.ofEpochSecond(set.datum), properties.zeitzone()).toString();
		String setTitel = anzeigetitel(set);
		List<String> artists = set.artists.values().stream().map(PhpText::klein).toList();
		List<String> probleme = new ArrayList<>();
		dsl.deleteFrom(MISCHUNGXL_NODES_TRACKS).where(MISCHUNGXL_NODES_TRACKS.NID.eq(nid)).execute();
		for (Track t : tracks) {
			if (t.audio.problem != null) {
				probleme.add(t.name + ": " + t.audio.problem);
			}
			String teil = tracks.size() > 1 ? " Part" + t.pos : "";
			String titel;
			List<String> trackArtists;
			String downloadname;
			if (art == Art.SET) {
				titel = setTitel + teil;
				trackArtists = artists;
				if (t.name.toLowerCase(Locale.ROOT).endsWith(".mp3")) {
					tagsSchreiben(nid, t.name, set, setTitel + teil, artists, datum, t.pos).ifPresent(probleme::add);
				}
				Matcher endung = ENDUNG.matcher("/" + nid + "/" + t.name);
				String suffix = " " + datum + teil + (endung.find() ? endung.group() : "");
				downloadname = abschneiden(PhpText.klein(set.titel.replace("/", "-")), 255 - PhpText.strlen(suffix)) + suffix;
			}
			else {
				titel = t.audio.tagTitel.isEmpty() ? urldecode(t.name) : t.audio.tagTitel;
				trackArtists = t.audio.tagArtists;
				downloadname = PhpText.klein(t.name);
			}
			Path datei = storage.verzeichnisZumLesen(Bereich.SET, nid).orElseThrow().resolve(t.name);
			dsl.insertInto(MISCHUNGXL_NODES_TRACKS)
					.set(MISCHUNGXL_NODES_TRACKS.NID, nid).set(MISCHUNGXL_NODES_TRACKS.POS, t.pos)
					.set(MISCHUNGXL_NODES_TRACKS.FILESTORAGE, 1)
					.set(MISCHUNGXL_NODES_TRACKS.FILEPATHRELATIVE, "/" + nid + "/" + t.name)
					.set(MISCHUNGXL_NODES_TRACKS.DOWNLOADFILENAME, zeichen(downloadname))
					.set(MISCHUNGXL_NODES_TRACKS.FILESIZE, (int) Math.min(Integer.MAX_VALUE, groesse(datei)))
					.set(MISCHUNGXL_NODES_TRACKS.MP3DURATION, (int) t.audio.dauer)
					.set(MISCHUNGXL_NODES_TRACKS.MP3FREQUENCY, t.audio.frequenz)
					.set(MISCHUNGXL_NODES_TRACKS.MP3BITRATE, t.audio.bitrate)
					.set(MISCHUNGXL_NODES_TRACKS.MP3MODE, t.audio.modus)
					.set(MISCHUNGXL_NODES_TRACKS.ARTISTS, zeichen(String.join(", ", trackArtists)))
					.set(MISCHUNGXL_NODES_TRACKS.TITLE, zeichen(titel))
					.set(MISCHUNGXL_NODES_TRACKS.FILEMD5, md5(datei))
					.execute();
		}
		for (Art tag : List.of(Art.SET, Art.ALBUM, Art.SINGLE)) {
			dsl.query("SELECT public." + (art == tag ? "mxl_setterm" : "mxl_unsetterm") + "(?, 'tags', ?)",
					tag.name().toLowerCase(Locale.ROOT), nid).execute();
		}
		dsl.update(NODE).set(NODE.CHANGED, (int) Instant.now().getEpochSecond()).where(NODE.NID.eq(nid)).execute();
		if (probleme.isEmpty()) {
			log.info("Track-Scan nid {}: {} Tracks ({})", nid, tracks.size(), art);
		}
		else {
			log.info("Track-Scan nid {}: {} Tracks ({}), {} Probleme: {}", nid, tracks.size(), art, probleme.size(),
					String.join("; ", probleme));
		}
		return new Ergebnis(tracks.size(), art, List.copyOf(probleme));
	}

	static Art art(List<Track> tracks) {
		if (tracks.isEmpty()) {
			return Art.KEINE;
		}
		long mittel = Math.round(tracks.stream().mapToDouble(t -> t.audio.dauer).sum() / tracks.size());
		if (tracks.size() <= MAX_TRACKS_SET && mittel >= MIN_MITTEL_SET) {
			return Art.SET;
		}
		if (mittel > 0 && mittel <= MAX_MITTEL_ALBUM) {
			return tracks.size() >= MIN_TRACKS_ALBUM ? Art.ALBUM : Art.SINGLE;
		}
		return Art.KEINE;
	}

	private SetDaten setDaten(int nid) {
		Record r = dsl.select(NODE.TITLE, NODE.CREATED, MISCHUNGXL_NODES.FULLTITLE, MISCHUNGXL_NODES.REPLACETITLE,
						MISCHUNGXL_NODES.ARTISTNIDS, MISCHUNGXL_NODES.SETCREATED)
				.from(NODE).join(MISCHUNGXL_NODES).on(MISCHUNGXL_NODES.NID.eq(NODE.NID))
				.where(NODE.NID.eq(nid)).fetchOne();
		if (r == null) {
			throw new IllegalArgumentException("Kein Set: " + nid);
		}
		Integer setcreated = r.get(MISCHUNGXL_NODES.SETCREATED);
		long datum = setcreated != null && setcreated > 0 ? setcreated : r.get(NODE.CREATED);
		Map<Integer, String> artists = new LinkedHashMap<>();
		Integer[] nids = r.get(MISCHUNGXL_NODES.ARTISTNIDS);
		if (nids != null && nids.length > 0) {
			// wie mischungxl_load: nach nid sortiert
			dsl.resultQuery("SELECT nid, title FROM node WHERE nid = ANY(?) ORDER BY nid", (Object) nids)
					.forEach(a -> artists.put(a.get(0, Integer.class), a.get(1, String.class)));
		}
		List<String> genres = dsl.resultQuery("""
				SELECT td.name FROM term_node tn JOIN node n ON n.vid = tn.vid JOIN term_data td ON td.tid = tn.tid
				 WHERE n.nid = ? AND td.vid = ?
				 ORDER BY td.weight, td.name""", nid, variablen.ganzzahl(DrupalVariablen.VOKABULAR_GENRES)).fetch(0, String.class);
		return new SetDaten(Objects.requireNonNullElse(r.get(NODE.TITLE), ""),
				Objects.requireNonNullElse(r.get(MISCHUNGXL_NODES.FULLTITLE), ""),
				Objects.requireNonNullElse(r.get(MISCHUNGXL_NODES.REPLACETITLE), ""), datum, artists, genres);
	}

	/** {@code get_title($node)}: Titel ohne führenden Artist, Platzhalter durch Artist-Namen ersetzt. */
	static String anzeigetitel(String replacetitle, String fulltitle, Map<Integer, String> artists) {
		String t = ERSTER_ARTIST.matcher(PhpText.alsBytes(replacetitle)).replaceAll("$1");
		t = PhpText.trim(PhpText.ausBytes(t), "\t .-_");
		for (Map.Entry<Integer, String> a : artists.entrySet()) {
			t = t.replace("${" + a.getKey() + "}", a.getValue());
		}
		return PLATZHALTER.matcher(t).find() || t.isEmpty() ? fulltitle : t;
	}

	private static String anzeigetitel(SetDaten set) {
		return anzeigetitel(set.replacetitle, set.fulltitle, set.artists);
	}

	private Audio lesen(Path datei) {
		try {
			AudioFile f = AudioFileIO.read(datei.toFile());
			AudioHeader h = f.getAudioHeader();
			String modus = h instanceof MP3AudioHeader mp3 ? mp3Modus(mp3.getChannels()) : kanaele(h.getChannels());
			Tag tag = f.getTag();
			String titel = tag == null ? "" : tag.getFirst(FieldKey.TITLE);
			List<String> artists = tag == null ? List.of() : tag.getAll(FieldKey.ARTIST);
			double dauer = h.getPreciseTrackLength();
			if (dauer <= 0 && h instanceof MP3AudioHeader mp3) {
				dauer = dauerAusErstemFrame(datei, mp3);
			}
			if (dauer <= 0) {
				return new Audio(geschaetzt(datei), 0, 0, "", titel, artists, "Dauer nicht lesbar, geschätzt");
			}
			// mittlere Bitrate wie Drupals VBR-Zweig (Größe·8/1000/Dauer): auch für VBR, m4a, flac sinnvoll; der Header-Wert
			// von jaudiotagger ist bei MPEG 2.5 falsch
			int bitrate = (int) (groesse(datei) * 8 / 1000.0 / dauer);
			return new Audio(dauer, bitrate, h.getSampleRateAsNumber(), modus, titel, artists, null);
		}
		catch (Exception e) {
			return new Audio(geschaetzt(datei), 0, 0, "", "", List.of(),
					"nicht lesbar (" + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage())
							+ "), Dauer geschätzt");
		}
	}

	/**
	 * Dauer aus der Bitrate des ersten Frames, wenn jaudiotagger keine liefert: bei Stream-Mitschnitten steht im
	 * Xing-Header die Frame-Zahl 0 (der Encoder trägt sie am Ende nicht nach). Für CBR genau, sonst eine Schätzung.
	 */
	private static double dauerAusErstemFrame(Path datei, MP3AudioHeader mp3) {
		try (FileChannel kanal = FileChannel.open(datei)) {
			ByteBuffer kopf = ByteBuffer.allocate(MPEGFrameHeader.HEADER_SIZE);
			kanal.read(kopf, mp3.getMp3StartByte());
			kopf.flip();
			Integer kbps = MPEGFrameHeader.parseMPEGHeader(kopf).getBitRate();
			long audio = kanal.size() - mp3.getMp3StartByte();
			return kbps == null || kbps <= 0 || audio <= 0 ? 0 : audio * 8 / (kbps * 1000.0);
		}
		catch (IOException | InvalidAudioFrameException | RuntimeException e) {
			return 0;
		}
	}

	private static double geschaetzt(Path datei) {
		return groesse(datei) / BYTE_JE_SEKUNDE_GESCHAETZT;
	}

	/**
	 * ID3v2.3 und ID3v1 wie Drupals {@code write_generic_tags} (andere Tags werden ersetzt); unverändert bleibt die
	 * Datei, wenn die Tags schon stimmen.
	 *
	 * @return Problem, falls das Schreiben scheitert
	 */
	private Optional<String> tagsSchreiben(int nid, String name, SetDaten set, String titel, List<String> artists,
			String datum, int pos) {
		String erster = artists.isEmpty() ? "" : artists.getFirst();
		Map<FieldKey, String> soll = new LinkedHashMap<>();
		soll.put(FieldKey.ALBUM, erster + " - " + anzeigetitel(set) + " " + datum);
		soll.put(FieldKey.TITLE, titel);
		soll.put(FieldKey.GENRE, id3Genre(set.genres));
		soll.put(FieldKey.ARTIST, String.join(", ", artists));
		soll.put(FieldKey.YEAR, datum.substring(0, 4));
		soll.put(FieldKey.TRACK, String.valueOf(pos));
		try {
			Path lesen = storage.verzeichnisZumLesen(Bereich.SET, nid).orElseThrow().resolve(name);
			MP3File vorher = (MP3File) AudioFileIO.read(lesen.toFile());
			if (vorher.hasID3v2Tag() && vorher.hasID3v1Tag()
					&& soll.entrySet().stream().allMatch(e -> e.getValue().equals(vorher.getID3v2Tag().getFirst(e.getKey())))) {
				return Optional.empty();
			}
			MP3File mp3 = (MP3File) AudioFileIO.read(storage.dateiZumSchreiben(Bereich.SET, nid, name).toFile());
			ID3v23Tag tag = new ID3v23Tag();
			for (Map.Entry<FieldKey, String> e : soll.entrySet()) {
				if (!e.getValue().isEmpty()) {
					tag.setField(e.getKey(), e.getValue());
				}
			}
			mp3.setID3v2Tag(tag);
			mp3.setID3v1Tag(new ID3v11Tag(tag));
			mp3.commit();
			return Optional.empty();
		}
		catch (Exception e) {
			log.warn("ID3 nicht geschrieben: nid {} {}", nid, e.toString());
			return Optional.of(name + ": ID3 nicht geschrieben (" + e.getClass().getSimpleName() + ")");
		}
	}

	private static String id3Genre(List<String> genres) {
		for (Map.Entry<String, String> g : GENRE_PRIORITAET.entrySet()) {
			if (genres.contains(g.getKey())) {
				return g.getValue();
			}
		}
		return genres.isEmpty() ? "" : genres.getFirst();
	}

	private static Map<String, String> genrePrioritaet() {
		Map<String, String> m = new LinkedHashMap<>();
		m.put("trance", "trance");
		m.put("progressive", "progressive");
		m.put("drum-and-bass", "Drum & Bass");
		m.put("chillout", "chillout");
		m.put("minimal", "minimal");
		m.put("electro", "Electronic");
		m.put("deep", "deep");
		m.put("house", "house");
		m.put("tech-house", "tech-house");
		m.put("techno", "techno");
		m.put("80er", "80er");
		m.put("90er", "90er");
		m.put("fun", "fun");
		m.put("radio", "radio");
		m.put("reggae", "reggae");
		m.put("soul", "soul");
		return m;
	}

	/** jaudiotagger-Modus → Drupals Bezeichnung. */
	private static String mp3Modus(String kanaele) {
		return switch (kanaele == null ? "" : kanaele.toLowerCase(Locale.ROOT)) {
			case "stereo" -> "stereo";
			case "joint stereo" -> "joint stereo";
			case "dual" -> "dual channel";
			case "mono" -> "single channel";
			default -> "";
		};
	}

	private static String kanaele(String kanaele) {
		return switch (kanaele == null ? "" : kanaele.trim()) {
			case "1" -> "single channel";
			case "2" -> "stereo";
			default -> mp3Modus(kanaele);
		};
	}

	/** {@code urldecode(basename(…))}; bei ungültiger Kodierung der Name selbst. */
	private static String urldecode(String name) {
		try {
			return URLDecoder.decode(name, StandardCharsets.UTF_8);
		}
		catch (IllegalArgumentException e) {
			return name;
		}
	}

	/** Höchstens {@code bytes} Bytes UTF-8, ohne ein Zeichen zu zerteilen ({@code substr} mit Korrektur). */
	static String abschneiden(String text, int bytes) {
		if (bytes <= 0) {
			return "";
		}
		if (PhpText.strlen(text) <= bytes) {
			return text;
		}
		StringBuilder s = new StringBuilder();
		int laenge = 0;
		for (int i = 0; i < text.length();) {
			int cp = text.codePointAt(i);
			int n = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8).length;
			if (laenge + n > bytes) {
				break;
			}
			s.appendCodePoint(cp);
			laenge += n;
			i += Character.charCount(cp);
		}
		return s.toString();
	}

	/** Spalten {@code varchar(255)}. */
	private static String zeichen(String text) {
		return text.length() <= 255 ? text : text.substring(0, 255);
	}

	private static long groesse(Path datei) {
		try {
			return Files.size(datei);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static String md5(Path datei) {
		try (InputStream in = new DigestInputStream(Files.newInputStream(datei), MessageDigest.getInstance("MD5"))) {
			in.transferTo(java.io.OutputStream.nullOutputStream());
			return HexFormat.of().formatHex(((DigestInputStream) in).getMessageDigest().digest());
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
