package de.zero.ebox.artist;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.jooq.DSLContext;
import org.jooq.Record;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import de.zero.ebox.media.Storage;
import de.zero.ebox.media.Storage.Bereich;
import de.zero.ebox.node.DrupalNodes;
import de.zero.ebox.node.PhpText;
import de.zero.ebox.user.DrupalProperties;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Artist-Abgleich (Block B, wie Drupals {@code LastFmFetcherService}, statt Last.fm mit freien Quellen, E6/21): den Artist
 * bei Deezer finden (gemerkte ID, sonst Suche nach Titel und Aliasen), Bilder ins Storage ({@code artistnodes/<nid>/}),
 * Genres von MusicBrainz (nur wenn der Artist keine hat), ähnliche Artists aus Deezer {@code related} (die ersten 10,
 * fehlende werden nach den Regeln der Erkennung angelegt); danach erst in 120 Tagen wieder. Bei Fehlern später erneut
 * (Fehlerzahl⁴ Stunden, höchstens 120 Tage). {@code lastfm_artistinfo} bleibt im Last.fm-Format (Android, SPA).
 */
@Service
public class ArtistAbgleich {

	static final int TAGE_BIS_NAECHSTER = 120;

	/** So viele ähnliche Artists aus {@code related}; Ähnlichkeit aus dem Rang: 1,0; 0,95; … 0,55. */
	static final int AEHNLICHE = 10;

	private static final Pattern DEEZER_BILD = Pattern.compile("^https?://.*/images/artist/[^/]+/[^/]+$");

	private static final Logger log = LoggerFactory.getLogger(ArtistAbgleich.class);

	private final DSLContext dsl;

	private final Deezer deezer;

	private final MusicBrainz musicBrainz;

	private final ArtistErkennung erkennung;

	private final ArtistQuelle quelle;

	private final ArtistAnlage anlage;

	private final DrupalNodes nodes;

	private final Storage storage;

	private final DrupalProperties drupal;

	private final JsonMapper mapper = JsonMapper.builder().build();

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
			.followRedirects(HttpClient.Redirect.NORMAL).build();

	public ArtistAbgleich(DSLContext dsl, Deezer deezer, MusicBrainz musicBrainz, ArtistErkennung erkennung,
			ArtistQuelle quelle, ArtistAnlage anlage, DrupalNodes nodes, Storage storage, DrupalProperties drupal) {
		this.dsl = dsl;
		this.deezer = deezer;
		this.musicBrainz = musicBrainz;
		this.erkennung = erkennung;
		this.quelle = quelle;
		this.anlage = anlage;
		this.nodes = nodes;
		this.storage = storage;
		this.drupal = drupal;
	}

	/** {@code ArtistDao::get_artist_to_fetch}: Artists an aktiven Sets, fällig, nicht va/blacklisted, jüngste Sets zuerst. */
	@Transactional(readOnly = true)
	public List<Integer> faellige(int limit) {
		return dsl.resultQuery("""
				SELECT aa.artistnid FROM (SELECT unnest(artistnids) AS artistnid, max(n.created) AS maxcreated
				                            FROM mischungxl_nodes mn JOIN node n ON n.nid = mn.nid AND n.status = 1
				                           GROUP BY artistnid) aa
				  JOIN node ann ON ann.nid = aa.artistnid AND ann.title <> 'va'
				  JOIN mischungxl_artist_nodes an ON an.nid = ann.nid AND an.lastfm_nexttry < extract(epoch FROM now())
				                                  AND an.artisttype <> 'blacklisted'
				 ORDER BY aa.maxcreated DESC, aa.artistnid
				 LIMIT ?""", limit).fetch(0, Integer.class);
	}

	/** Ergebnis eines Abgleichs. */
	public enum Ergebnis {
		ABGEGLICHEN, NICHT_GEFUNDEN, GESTOERT
	}

	/** Gleicht einen Artist ab (eine Transaktion; Bilder liegen danach im Storage, auch wenn sie zurückrollt). */
	@Transactional
	public Ergebnis abgleichen(int nid) {
		Record a = dsl.resultQuery("""
				SELECT n.title, an.aliases, an.lastfm_errorcount, an.lastfm_artistinfo
				  FROM mischungxl_artist_nodes an JOIN node n ON n.nid = an.nid
				 WHERE an.nid = ?""", nid).fetchOne();
		if (a == null) {
			return Ergebnis.NICHT_GEFUNDEN;
		}
		String titel = a.get("title", String.class);
		List<String> namen = new ArrayList<>();
		namen.add(titel);
		String[] aliases = a.get("aliases", String[].class);
		if (aliases != null) {
			namen.addAll(List.of(aliases));
		}
		int fehler = a.get("lastfm_errorcount", Integer.class) == null ? 0 : a.get("lastfm_errorcount", Integer.class);
		ArtistQuelle.Kennungen kennungen = quelle.lesen(nid);
		Optional<Deezer.Artist> gefunden;
		try {
			gefunden = deezerArtist(kennungen.deezerId(), namen);
		}
		catch (QuelleNichtErreichbarException e) {
			log.warn("Artist-Abgleich nid {} ({}): {}", nid, titel, e.getMessage());
			fehlerVermerken(nid, fehler);
			return Ergebnis.GESTOERT;
		}
		if (gefunden.isEmpty()) {
			fehlerVermerken(nid, fehler);
			return Ergebnis.NICHT_GEFUNDEN;
		}
		Deezer.Artist artist = gefunden.get();
		if (!Long.valueOf(artist.id()).equals(kennungen.deezerId())) {
			quelle.deezerMerken(nid, artist.id());
		}
		ObjectNode artistinfo = gespeicherteInfo(a.get("lastfm_artistinfo", String.class));
		if (artistinfo.path("name").asString("").isBlank()) {
			artistinfo.put("name", artist.name());
		}
		boolean bilderLokal;
		try {
			bilderLokal = bilderHolen(nid, artistinfo, artist.roh());
		}
		catch (IOException | RuntimeException e) {
			log.warn("Artist-Abgleich nid {}: Bilder nicht geholt ({})", nid, e.toString());
			fehlerVermerken(nid, fehler);
			return Ergebnis.GESTOERT;
		}
		int jetzt = jetzt();
		dsl.query("""
				UPDATE mischungxl_artist_nodes SET lastfm_artistinfo = ?, lastfm_artistname = ?, lastfm_img_local = ?
				 WHERE nid = ?""", mapper.writeValueAsString(artistinfo), artist.name(), bilderLokal, nid).execute();
		if (genresUebernehmen(nid, artist.name(), kennungen.mbid())) {
			dsl.query("SELECT public.mxl_setze_nodes_auf_redetect_artist(?)", nid).execute();
		}
		if (hatSets(nid)) {
			try {
				aehnlicheVerknuepfen(nid, artist.id(), jetzt);
			}
			catch (QuelleNichtErreichbarException e) {
				log.warn("Artist-Abgleich nid {} ({}): ähnliche Artists – {}", nid, titel, e.getMessage());
				fehlerVermerken(nid, fehler);
				return Ergebnis.GESTOERT;
			}
		}
		// save_next_try
		dsl.query("""
				UPDATE mischungxl_artist_nodes SET lastfm_errorcount = 0, lastfm_artistinfo_timestamp = ?, lastfm_nexttry = ?
				 WHERE nid = ?""", jetzt, jetzt + TAGE_BIS_NAECHSTER * 24 * 60 * 60, nid).execute();
		nodes.geaendert(nid, jetzt);
		return Ergebnis.ABGEGLICHEN;
	}

	/**
	 * Der Deezer-Artist: die gemerkte ID, solange ihr Name noch zu einem unserer Namen passt; sonst der ähnlichste
	 * Suchtreffer zu Titel oder Alias (> 70 %, wie früher bei Last.fm). Keine Fan-Schwelle: der Artist gibt es bei uns schon.
	 */
	private Optional<Deezer.Artist> deezerArtist(@Nullable Long gemerkt, List<String> namen) {
		if (gemerkt != null) {
			Optional<Deezer.Artist> artist = deezer.artist(gemerkt).filter(d -> passtZu(d, namen));
			if (artist.isPresent()) {
				return artist;
			}
		}
		for (String name : namen) {
			if (name == null || name.isBlank()) {
				continue;
			}
			Optional<Deezer.Artist> treffer = ArtistErkennung.bester(PhpText.klein(name), deezer.suche(name, ArtistErkennung.SUCHTREFFER))
					.filter(d -> passtZu(d, namen));
			if (treffer.isPresent()) {
				return treffer;
			}
		}
		return Optional.empty();
	}

	private static boolean passtZu(Deezer.Artist artist, List<String> namen) {
		String gefunden = PhpText.klein(artist.name());
		return namen.stream().filter(n -> n != null && !n.isBlank())
				.anyMatch(n -> ArtistErkennung.aehnlichkeitProzent(gefunden, PhpText.klein(n)) > 70);
	}

	private ObjectNode gespeicherteInfo(@Nullable String json) {
		if (json != null && !json.isBlank()) {
			try {
				if (mapper.readTree(json) instanceof ObjectNode info) {
					return info;
				}
			}
			catch (RuntimeException e) {
				// unbrauchbar (Drupal speicherte teils PHP-serialisiert): neu anfangen
			}
		}
		return mapper.createObjectNode();
	}

	/** {@code processFetchError}: Fehlerzahl + 1, nächster Versuch in Fehlerzahl⁴ Stunden (höchstens 120 Tage). */
	private void fehlerVermerken(int nid, int fehlerBisher) {
		int fehler = fehlerBisher + 1;
		long sekunden = Math.min((long) Math.pow(fehler, 4) * 60 * 60, TAGE_BIS_NAECHSTER * 24L * 60 * 60);
		int jetzt = jetzt();
		dsl.query("UPDATE mischungxl_artist_nodes SET lastfm_errorcount = ?, lastfm_nexttry = ? WHERE nid = ?",
				(short) Math.min(fehler, Short.MAX_VALUE), (int) (jetzt + sekunden), nid).execute();
		nodes.geaendert(nid, jetzt);
	}

	/**
	 * {@code ArtistImageFetcher::fetch_images}: Bilder des Deezer-Artists in vier Größen ins Storage, {@code image} der
	 * Info durch die lokalen URLs ersetzen, verwaiste Dateien löschen.
	 *
	 * @return true, wenn es lokale Bilder gibt
	 */
	private boolean bilderHolen(int nid, ObjectNode artistinfo, JsonNode deezerArtist) throws IOException {
		ArrayNode bilder = mapper.createArrayNode();
		Set<String> neu = new LinkedHashSet<>();
		Map<String, String> groessen = new LinkedHashMap<>();
		groessen.put("mega", "picture_xl");
		groessen.put("extralarge", "picture_big");
		groessen.put("large", "picture_medium");
		groessen.put("small", "picture_small");
		for (Map.Entry<String, String> g : groessen.entrySet()) {
			String url = deezerArtist.path(g.getValue()).asString("");
			if (!DEEZER_BILD.matcher(url).matches()) {
				continue;
			}
			Optional<String> datei = bildSpeichern(nid, url);
			if (datei.isPresent()) {
				neu.add(datei.get());
				ObjectNode bild = bilder.addObject();
				bild.put("size", g.getKey());
				bild.put("#text", drupal.baseUrl() + "/artist/" + nid + "/" + datei.get());
			}
		}
		storage.verzeichnisZumLesen(Bereich.ARTIST, nid).ifPresent(verzeichnis -> {
			for (Path alt : storage.dateien(Bereich.ARTIST, nid)) {
				if (!neu.contains(alt.getFileName().toString())) {
					storage.loeschen(Bereich.ARTIST, nid, alt.getFileName().toString());
				}
			}
		});
		artistinfo.set("image", bilder);
		return !neu.isEmpty();
	}

	/**
	 * Lädt das Bild (wenn es nicht schon da ist) und verwirft Deezers Platzhalter; Name = letzter Teil der URL. Anders als
	 * Drupal ({@code copy()}) gelten leere Dateien als fehlend und leere Antworten als kein Bild: sonst bleibt eine leere
	 * Datei für immer liegen und wird mit 200 ausgeliefert.
	 */
	private Optional<String> bildSpeichern(int nid, String url) throws IOException {
		String name = url.substring(url.lastIndexOf('/') + 1);
		Storage.pruefeName(name);
		Optional<byte[]> vorhanden = storage.verzeichnisZumLesen(Bereich.ARTIST, nid).map(v -> v.resolve(name))
				.filter(Files::isRegularFile).map(ArtistAbgleich::lesen);
		if (vorhanden.isPresent() && !Deezer.istPlatzhalter(vorhanden.get())) {
			return Optional.of(name);
		}
		byte[] bild = holen(URI.create(url));
		if (Deezer.istPlatzhalter(bild)) {
			return Optional.empty();
		}
		Path ziel = storage.dateiZumSchreiben(Bereich.ARTIST, nid, name);
		Path teil = ziel.resolveSibling(".bild-" + name);
		Files.write(teil, bild);
		Files.move(teil, ziel, StandardCopyOption.REPLACE_EXISTING);
		return Optional.of(name);
	}

	/**
	 * {@code update_taxonomy_terms}, Genres jetzt von MusicBrainz: nur ohne Genres; über {@code mxl_set_genres_on_artist}
	 * auf unsere Genre-Liste abgebildet. MusicBrainz gestört: ohne Genres weiter (nächster Versuch in 120 Tagen).
	 *
	 * @return true, wenn der Artist dadurch Genres bekommen hat
	 */
	private boolean genresUebernehmen(int nid, String deezerName, @Nullable String gemerkteMbid) {
		if (genreZahl(nid) > 0) {
			return false;
		}
		List<String> genres;
		try {
			String mbid = gemerkteMbid;
			if (mbid == null) {
				mbid = musicBrainz.mbid(deezerName).orElse(null);
				if (mbid == null) {
					return false;
				}
				quelle.mbidMerken(nid, mbid);
			}
			genres = musicBrainz.genres(mbid).stream().map(PhpText::klein).toList();
		}
		catch (QuelleNichtErreichbarException e) {
			log.warn("Artist-Abgleich nid {}: keine Genres ({})", nid, e.getMessage());
			return false;
		}
		if (genres.isEmpty()) {
			return false;
		}
		dsl.query("SELECT public.mxl_set_genres_on_artist(?::text[], ?)", (Object) genres.toArray(String[]::new), nid).execute();
		return genreZahl(nid) > 0;
	}

	private int genreZahl(int nid) {
		Integer terms = dsl.resultQuery("SELECT count(*) FROM term_node tn JOIN node n ON n.vid = tn.vid WHERE n.nid = ?", nid)
				.fetchOne(0, Integer.class);
		return terms == null ? 0 : terms;
	}

	/**
	 * {@code LastFmSimilarArtistFetcher}, jetzt aus Deezer {@code related}: Verknüpfungen neu (bleibt keine übrig, bleibt die
	 * bisherige Liste); fehlende Artists anlegen,
	 * wenn sie die Regeln der Erkennung erfüllen (Fan-Schwelle, Stoppliste, Bild) – das merkt Sets zur Neuerkennung vor.
	 * Ähnliche ohne eigene Sets gleicht Block B nie ab ({@link #faellige}): ohne lokales Bild bekommen sie hier das Bild
	 * aus der {@code related}-Antwort (Abweichung von Drupal, dort blieben sie ohne Bild); Termin, Genres und ähnliche
	 * Artists bleiben dem eigenen Abgleich, sobald sie Sets haben.
	 */
	private void aehnlicheVerknuepfen(int nid, long deezerId, int jetzt) {
		List<Deezer.Artist> liste = deezer.verwandte(deezerId);
		Map<Integer, Double> ziele = new LinkedHashMap<>();
		for (int rang = 0; rang < Math.min(AEHNLICHE, liste.size()); rang++) {
			Deezer.Artist aehnlich = liste.get(rang);
			List<Integer> vorhanden = anlage.artistsMitName(aehnlich.name());
			Integer ziel = null;
			if (vorhanden.size() == 1) {
				ziel = vorhanden.getFirst();
			}
			else if (vorhanden.isEmpty() && erkennung.anlegbar(aehnlich)) {
				ziel = anlage.anlegen(aehnlich.name(), 0, jetzt).orElse(null);
				if (ziel != null) {
					quelle.deezerMerken(ziel, aehnlich.id());
				}
			}
			if (ziel != null && ziel != nid && !ziele.containsKey(ziel)) {
				bildFuerAehnlichen(ziel, aehnlich);
				ziele.put(ziel, 1.0 - rang * 0.05);
			}
		}
		if (ziele.isEmpty()) {
			// Deezer kennt (bei uns) keine ähnlichen Artists, oft bei kleinen DJs: die bisherige Liste bleibt
			return;
		}
		dsl.query("DELETE FROM mischungxl_term_artist_artist WHERE nid_src = ?", nid).execute();
		ziele.forEach((ziel, match) -> dsl.query("""
				INSERT INTO mischungxl_term_artist_artist (nid_src, nid_dst, match, last_update) VALUES (?, ?, ?, ?)
				ON CONFLICT DO NOTHING""", nid, ziel, match, jetzt).execute());
	}

	/** Bild für einen ähnlichen Artist ohne Sets und ohne lokales Bild; gestört: ohne Bild weiter. */
	private void bildFuerAehnlichen(int nid, Deezer.Artist aehnlich) {
		Record a = dsl.resultQuery("SELECT lastfm_img_local, lastfm_artistinfo FROM mischungxl_artist_nodes WHERE nid = ?", nid)
				.fetchOne();
		if (a == null || Boolean.TRUE.equals(a.get("lastfm_img_local", Boolean.class)) || hatSets(nid)) {
			return;
		}
		ObjectNode artistinfo = gespeicherteInfo(a.get("lastfm_artistinfo", String.class));
		if (artistinfo.path("name").asString("").isBlank()) {
			artistinfo.put("name", aehnlich.name());
		}
		boolean bilderLokal;
		try {
			bilderLokal = bilderHolen(nid, artistinfo, aehnlich.roh());
		}
		catch (IOException | RuntimeException e) {
			log.warn("Artist-Abgleich: Bild für ähnlichen Artist nid {} nicht geholt ({})", nid, e.toString());
			return;
		}
		if (bilderLokal) {
			dsl.query("""
					UPDATE mischungxl_artist_nodes SET lastfm_artistinfo = ?, lastfm_artistname = ?, lastfm_img_local = true
					 WHERE nid = ?""", mapper.writeValueAsString(artistinfo), aehnlich.name(), nid).execute();
		}
	}

	private boolean hatSets(int nid) {
		return dsl.fetchExists(dsl.selectOne().from("mischungxl_nodes").where("artistnids && ARRAY[?]::integer[]", nid));
	}

	private byte[] holen(URI uri) throws IOException {
		HttpRequest anfrage = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30)).GET().build();
		try {
			HttpResponse<InputStream> antwort = http.send(anfrage, HttpResponse.BodyHandlers.ofInputStream());
			try (InputStream in = antwort.body()) {
				if (antwort.statusCode() != 200) {
					throw new IOException("HTTP " + antwort.statusCode() + " für " + uri.getHost());
				}
				return in.readNBytes(20 * 1024 * 1024);
			}
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException(e);
		}
	}

	private static byte[] lesen(Path datei) {
		try {
			return Files.readAllBytes(datei);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}


	private static int jetzt() {
		return (int) Instant.now().getEpochSecond();
	}

}
