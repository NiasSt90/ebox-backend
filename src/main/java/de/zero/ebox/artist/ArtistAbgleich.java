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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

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
 * Artist-Abgleich (Block B, wie Drupals {@code LastFmFetcherService}): Info von Last.fm, Bilder über die Deezer-Suche
 * ins Storage ({@code artistnodes/<nid>/}), Genres aus den Last.fm-Tags (nur wenn der Artist keine hat), ähnliche
 * Artists (Treffer ≥ 0,5, fehlende werden angelegt); danach erst in 120 Tagen wieder. Bei Fehlern später erneut
 * (Fehlerzahl⁴ Stunden, höchstens 120 Tage).
 */
@Service
public class ArtistAbgleich {

	static final int TAGE_BIS_NAECHSTER = 120;

	static final double MIN_AEHNLICHKEIT = 0.5;

	/** Platzhalterbilder von Deezer ({@code ArtistImageFetcher}). */
	private static final Set<String> BILDER_GESPERRT = Set.of("c5de683e94800f46afe55d5c47bb6b3e",
			"e90e22f0f36703ae3a48bf978232938b", "b9bb96540648f9a7093710fb00617985", "26d60350c97980a3535682630e0a2afe",
			"b1f6063d1919b507c05c4eafd5ebcbd8", "069fa49fb8448d7d8355e09a66bd7573", "3f84b83664cefe811c4758165f91ec89",
			"7495541663c374be672ab9f761d858a1");

	private static final Pattern DEEZER_BILD = Pattern.compile("^https?://.*/images/artist/[^/]+/[^/]+$");

	private static final Logger log = LoggerFactory.getLogger(ArtistAbgleich.class);

	private final DSLContext dsl;

	private final LastFm lastFm;

	private final ArtistAnlage anlage;

	private final DrupalNodes nodes;

	private final Storage storage;

	private final DrupalProperties drupal;

	private final String deezerUrl;

	private final JsonMapper mapper = JsonMapper.builder().build();

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
			.followRedirects(HttpClient.Redirect.NORMAL).build();

	public ArtistAbgleich(DSLContext dsl, LastFm lastFm, ArtistAnlage anlage, DrupalNodes nodes, Storage storage,
			DrupalProperties drupal, @Value("${ebox.deezer.url:https://api.deezer.com}") String deezerUrl) {
		this.dsl = dsl;
		this.lastFm = lastFm;
		this.anlage = anlage;
		this.nodes = nodes;
		this.storage = storage;
		this.drupal = drupal;
		this.deezerUrl = deezerUrl;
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
		ABGEGLICHEN, NICHT_GEFUNDEN, GESTOERT,
		/** Last.fm verweigert den Zugang (z. B. Fehler 33): nur die Deezer-Bilder aufgefrischt, nächster Termin regulär */
		OHNE_LASTFM
	}

	/** Gleicht einen Artist ab (eine Transaktion; Bilder liegen danach im Storage, auch wenn sie zurückrollt). */
	@Transactional
	public Ergebnis abgleichen(int nid) {
		Record a = dsl.resultQuery("""
				SELECT n.title, an.aliases, an.lastfm_errorcount, an.lastfm_artistinfo, an.lastfm_artistname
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
		Optional<JsonNode> info;
		try {
			info = lastFm.passendeInfo(namen);
		}
		catch (LastFmNichtErreichbarException e) {
			log.warn("Artist-Abgleich nid {} ({}): Last.fm gestört bei artist.getinfo ({})", nid, titel, e.getMessage());
			fehlerVermerken(nid, fehler);
			return Ergebnis.GESTOERT;
		}
		catch (LastFmGesperrtException e) {
			return nurBilder(nid, titel, a.get("lastfm_artistname", String.class), a.get("lastfm_artistinfo", String.class), fehler);
		}
		if (info.isEmpty()) {
			fehlerVermerken(nid, fehler);
			return Ergebnis.NICHT_GEFUNDEN;
		}
		ObjectNode artistinfo = (ObjectNode) info.get().deepCopy();
		boolean bilderLokal;
		try {
			bilderLokal = bilderHolen(nid, artistinfo);
		}
		catch (IOException | RuntimeException e) {
			log.warn("Artist-Abgleich nid {}: Bilder nicht geholt ({})", nid, e.toString());
			fehlerVermerken(nid, fehler);
			return Ergebnis.GESTOERT;
		}
		int jetzt = jetzt();
		dsl.query("""
				UPDATE mischungxl_artist_nodes SET lastfm_artistinfo = ?, lastfm_artistname = ?, lastfm_img_local = ?
				 WHERE nid = ?""", mapper.writeValueAsString(artistinfo), artistinfo.path("name").asString(""),
				bilderLokal, nid).execute();
		boolean genresNeu = genresUebernehmen(nid, artistinfo);
		if (genresNeu) {
			dsl.query("SELECT public.mxl_setze_nodes_auf_redetect_artist(?)", nid).execute();
		}
		if (hatSets(nid)) {
			try {
				aehnlicheVerknuepfen(nid, titel, jetzt);
			}
			catch (LastFmNichtErreichbarException e) {
				log.warn("Artist-Abgleich nid {} ({}): Last.fm gestört bei artist.getsimilar ({})", nid, titel, e.getMessage());
				fehlerVermerken(nid, fehler);
				return Ergebnis.GESTOERT;
			}
			catch (LastFmGesperrtException e) {
				// ähnliche Artists bleiben, wie sie sind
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
	 * Ohne Last.fm: Deezer-Bilder über den bisherigen Last.fm-Namen (sonst den Titel) holen und in der gespeicherten
	 * Artist-Info ersetzen; Fehlerzahl bleibt, nächster Versuch regulär. Genres und ähnliche Artists bleiben unverändert.
	 */
	private Ergebnis nurBilder(int nid, String titel, @Nullable String lastFmName, @Nullable String gespeicherteInfo,
			int fehler) {
		ObjectNode artistinfo = gespeicherteInfo(gespeicherteInfo);
		if (artistinfo.path("name").asString("").isBlank()) {
			artistinfo.put("name", lastFmName == null || lastFmName.isBlank() ? titel : lastFmName);
		}
		boolean bilderLokal;
		try {
			bilderLokal = bilderHolen(nid, artistinfo);
		}
		catch (IOException | RuntimeException e) {
			log.warn("Artist-Abgleich nid {}: Bilder nicht geholt ({})", nid, e.toString());
			fehlerVermerken(nid, fehler);
			return Ergebnis.GESTOERT;
		}
		int jetzt = jetzt();
		dsl.query("""
				UPDATE mischungxl_artist_nodes SET lastfm_artistinfo = ?, lastfm_img_local = ?, lastfm_nexttry = ?
				 WHERE nid = ?""", mapper.writeValueAsString(artistinfo), bilderLokal,
				jetzt + TAGE_BIS_NAECHSTER * 24 * 60 * 60, nid).execute();
		nodes.geaendert(nid, jetzt);
		return Ergebnis.OHNE_LASTFM;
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
	 * {@code ArtistImageFetcher::fetch_images}: Deezer-Suche nach dem Last.fm-Namen, Bilder in vier Größen ins Storage,
	 * {@code image} der Info durch die lokalen URLs ersetzen, verwaiste Dateien löschen.
	 *
	 * @return true, wenn es lokale Bilder gibt
	 */
	private boolean bilderHolen(int nid, ObjectNode artistinfo) throws IOException {
		URI suche = UriComponentsBuilder.fromUriString(deezerUrl).path("/search/artist/")
				.queryParam("q", artistinfo.path("name").asString("")).queryParam("strict", "on").queryParam("index", "0")
				.queryParam("limit", "1").queryParam("output", "json").encode().build().toUri();
		JsonNode antwort = mapper.readTree(holen(suche));
		ArrayNode bilder = mapper.createArrayNode();
		Set<String> neu = new LinkedHashSet<>();
		JsonNode daten = antwort.path("data");
		if (daten.isArray() && !daten.isEmpty()) {
			JsonNode deezer = daten.path(0);
			Map<String, String> groessen = new LinkedHashMap<>();
			groessen.put("mega", "picture_xl");
			groessen.put("extralarge", "picture_big");
			groessen.put("large", "picture_medium");
			groessen.put("small", "picture_small");
			for (Map.Entry<String, String> g : groessen.entrySet()) {
				String url = deezer.path(g.getValue()).asString("");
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
		if (vorhanden.isPresent() && vorhanden.get().length > 0 && !BILDER_GESPERRT.contains(md5(vorhanden.get()))) {
			return Optional.of(name);
		}
		byte[] bild = holen(URI.create(url));
		if (bild.length == 0 || BILDER_GESPERRT.contains(md5(bild))) {
			return Optional.empty();
		}
		Path ziel = storage.dateiZumSchreiben(Bereich.ARTIST, nid, name);
		Path teil = ziel.resolveSibling(".bild-" + name);
		Files.write(teil, bild);
		Files.move(teil, ziel, StandardCopyOption.REPLACE_EXISTING);
		return Optional.of(name);
	}

	/** {@code update_taxonomy_terms}: nur ohne Genres; Tags klein, per Parameter (Drupal: SQL-Injection über {@code t()}). */
	private boolean genresUebernehmen(int nid, JsonNode artistinfo) {
		Integer terms = dsl.resultQuery("SELECT count(*) FROM term_node tn JOIN node n ON n.vid = tn.vid WHERE n.nid = ?", nid)
				.fetchOne(0, Integer.class);
		if (terms != null && terms > 0) {
			return false;
		}
		List<String> tags = new ArrayList<>();
		for (JsonNode tag : artistinfo.path("tags").path("tag")) {
			String name = PhpText.klein(tag.path("name").asString(""));
			if (!name.isEmpty()) {
				tags.add(name);
			}
		}
		if (tags.isEmpty()) {
			return false;
		}
		dsl.query("SELECT public.mxl_set_genres_on_artist(?::text[], ?)", (Object) tags.toArray(String[]::new), nid).execute();
		return true;
	}

	/** {@code LastFmSimilarArtistFetcher}: Verknüpfungen neu, fehlende Artists anlegen. */
	private void aehnlicheVerknuepfen(int nid, String titel, int jetzt) {
		JsonNode liste = lastFm.aehnliche(titel);
		dsl.query("DELETE FROM mischungxl_term_artist_artist WHERE nid_src = ?", nid).execute();
		for (JsonNode aehnlich : liste) {
			double match = aehnlich.path("match").asDouble(0);
			String name = aehnlich.path("name").asString("");
			if (match < MIN_AEHNLICHKEIT || name.isBlank()) {
				continue;
			}
			List<Integer> vorhanden = anlage.artistsMitName(name);
			Integer ziel = vorhanden.size() == 1 ? vorhanden.getFirst()
					: vorhanden.isEmpty() ? anlage.anlegen(name, 0, jetzt).orElse(null) : null;
			if (ziel == null || ziel == nid) {
				continue;
			}
			dsl.query("""
					INSERT INTO mischungxl_term_artist_artist (nid_src, nid_dst, match, last_update) VALUES (?, ?, ?, ?)
					ON CONFLICT DO NOTHING""", nid, ziel, match, jetzt).execute();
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

	private static String md5(byte[] daten) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(daten));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private static int jetzt() {
		return (int) Instant.now().getEpochSecond();
	}

}
