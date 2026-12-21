package de.zero.ebox;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.json.JsonMapper;

/**
 * Deezer- und MusicBrainz-Ersatz für Tests (E6/21): Deezer kennt die per {@link #artist} angelegten Namen (Suche: Name
 * enthält die Anfrage oder umgekehrt, ohne Groß/Klein), {@code related} aus {@link #verwandte}, Bilder in vier Größen;
 * MusicBrainz kennt die per {@link #genres} angelegten Namen.
 */
public final class FakeArtistQuellen {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private record Artist(long id, String name, long fans) {
	}

	private final HttpServer server;

	private final AtomicLong naechsteId = new AtomicLong(100);

	private final Map<String, Artist> artists = new ConcurrentHashMap<>();

	private final Map<String, List<String>> verwandte = new ConcurrentHashMap<>();

	private final Map<String, List<String>> genres = new ConcurrentHashMap<>();

	private final Set<String> leereBilder = ConcurrentHashMap.newKeySet();

	private final Set<Long> ohneBild = ConcurrentHashMap.newKeySet();

	private final Map<String, AtomicInteger> anfragen = new ConcurrentHashMap<>();

	private volatile boolean deezerGestoert;

	private volatile boolean musicbrainzGestoert;

	public FakeArtistQuellen() {
		try {
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
		server.createContext("/search/artist", this::deezerSuche);
		server.createContext("/artist/", this::deezerArtist);
		server.createContext("/images/artist/", ex -> {
			zaehlen("bild");
			String pfad = ex.getRequestURI().getPath();
			boolean ohne = ohneBild.stream().anyMatch(id -> pfad.contains("/abc" + id + "/"));
			antworten(ex, 200, ohne || leereBilder.contains(pfad.substring(pfad.lastIndexOf('/') + 1)) ? "" : "BILD " + pfad);
		});
		server.createContext("/ws/2/artist/", this::musicBrainz);
		server.start();
	}

	private void deezerSuche(HttpExchange ex) throws IOException {
		zaehlen("suche");
		if (deezerGestoert) {
			quota(ex);
			return;
		}
		String q = parameter(ex).getOrDefault("q", "").toLowerCase();
		List<Map<String, Object>> daten = new ArrayList<>();
		for (Artist a : artists.values()) {
			String n = a.name().toLowerCase();
			if (!q.isEmpty() && (n.contains(q) || q.contains(n))) {
				daten.add(json(a));
			}
		}
		antworten(ex, 200, MAPPER.writeValueAsString(Map.of("data", daten, "total", daten.size())));
	}

	private void deezerArtist(HttpExchange ex) throws IOException {
		if (deezerGestoert) {
			quota(ex);
			return;
		}
		String[] teile = ex.getRequestURI().getPath().split("/");
		long id = Long.parseLong(teile[2]);
		Artist artist = artists.values().stream().filter(a -> a.id() == id).findFirst().orElse(null);
		if (artist == null) {
			antworten(ex, 200, "{\"error\":{\"type\":\"DataException\",\"message\":\"no data\",\"code\":800}}");
			return;
		}
		if (teile.length > 3 && "related".equals(teile[3])) {
			zaehlen("related");
			List<Map<String, Object>> daten = verwandte.getOrDefault(artist.name().toLowerCase(), List.of()).stream()
					.map(n -> json(artists.get(n.toLowerCase()))).toList();
			antworten(ex, 200, MAPPER.writeValueAsString(Map.of("data", daten, "total", daten.size())));
			return;
		}
		zaehlen("artist");
		antworten(ex, 200, MAPPER.writeValueAsString(json(artist)));
	}

	private void musicBrainz(HttpExchange ex) throws IOException {
		if (musicbrainzGestoert) {
			antworten(ex, 503, "{\"error\":\"Your requests are exceeding the allowable rate limit.\"}");
			return;
		}
		String pfad = ex.getRequestURI().getPath();
		if (pfad.equals("/ws/2/artist/")) {
			zaehlen("musicbrainz-suche");
			String query = parameter(ex).getOrDefault("query", "");
			String name = query.replaceFirst("^artist:\"", "").replaceFirst("\"$", "").replace("\\\"", "\"").toLowerCase();
			List<Map<String, Object>> treffer = genres.containsKey(name)
					? List.of(Map.of("id", mbid(name), "name", name, "score", 100))
					: List.of();
			antworten(ex, 200, MAPPER.writeValueAsString(Map.of("artists", treffer)));
			return;
		}
		zaehlen("musicbrainz-artist");
		String mbid = pfad.substring("/ws/2/artist/".length());
		String name = genres.keySet().stream().filter(n -> mbid(n).equals(mbid)).findFirst().orElse(null);
		if (name == null) {
			antworten(ex, 404, "{\"error\":\"Not Found\"}");
			return;
		}
		List<String> liste = genres.get(name);
		List<Map<String, Object>> g = new ArrayList<>();
		for (int i = 0; i < liste.size(); i++) {
			g.add(Map.of("name", liste.get(i), "count", liste.size() - i));
		}
		antworten(ex, 200, MAPPER.writeValueAsString(Map.of("id", mbid, "name", name, "genres", g)));
	}

	private static String mbid(String name) {
		return "00000000-0000-0000-0000-" + String.format("%012x", Math.abs((long) name.hashCode()));
	}

	private Map<String, Object> json(Artist a) {
		String basis = basis() + "/images/artist/abc" + a.id() + "/";
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("id", a.id());
		m.put("name", a.name());
		m.put("nb_fan", a.fans());
		m.put("picture_small", basis + "56x56-000000-80-0-0.jpg");
		m.put("picture_medium", basis + "250x250-000000-80-0-0.jpg");
		m.put("picture_big", basis + "500x500-000000-80-0-0.jpg");
		m.put("picture_xl", basis + "1000x1000-000000-80-0-0.jpg");
		m.put("type", "artist");
		return m;
	}

	/** Basis-URL für Deezer und MusicBrainz. */
	public String basis() {
		return "http://127.0.0.1:" + server.getAddress().getPort();
	}

	/** Deezer kennt den Artist mit so vielen Fans; Rückgabe: seine Deezer-ID. */
	public long artist(String name, long fans) {
		Artist a = new Artist(naechsteId.incrementAndGet(), name, fans);
		artists.put(name.toLowerCase(), a);
		return a.id();
	}

	/** Deezer {@code related} für den Artist: diese Namen (müssen per {@link #artist} angelegt sein), ähnlichste zuerst. */
	public void verwandte(String name, String... namen) {
		verwandte.put(name.toLowerCase(), List.of(namen));
	}

	/** MusicBrainz kennt den Artist (Score 100) mit diesen Genres, häufigste zuerst. */
	public void genres(String name, String... genreNamen) {
		genres.put(name.toLowerCase(), List.of(genreNamen));
	}

	/** Deezer antwortet mit dem Quota-Fehler (Code 4). */
	public void deezerGestoert(boolean gestoert) {
		this.deezerGestoert = gestoert;
	}

	public void musicbrainzGestoert(boolean gestoert) {
		this.musicbrainzGestoert = gestoert;
	}

	/** Alle Bilder dieses Artists kommen leer (Deezer hat kein Bild). */
	public void ohneBild(long deezerId) {
		ohneBild.add(deezerId);
	}

	/** Die Deezer-Bilder mit diesem Dateinamen kommen mit HTTP 200, aber leer. */
	public void leeresBild(String dateiname) {
		leereBilder.add(dateiname);
	}

	/** Zahl der Anfragen einer Art: suche, artist, related, bild, musicbrainz-suche, musicbrainz-artist. */
	public int anfragen(String art) {
		return anfragen.getOrDefault(art, new AtomicInteger()).get();
	}

	/** Alles vergessen (zwischen Tests). */
	public void zuruecksetzen() {
		artists.clear();
		verwandte.clear();
		genres.clear();
		leereBilder.clear();
		ohneBild.clear();
		anfragen.clear();
		deezerGestoert = false;
		musicbrainzGestoert = false;
	}

	private void zaehlen(String art) {
		anfragen.computeIfAbsent(art, k -> new AtomicInteger()).incrementAndGet();
	}

	private static void quota(HttpExchange ex) throws IOException {
		antworten(ex, 200, "{\"error\":{\"type\":\"Exception\",\"message\":\"Quota limit exceeded\",\"code\":4}}");
	}

	private static Map<String, String> parameter(HttpExchange ex) {
		Map<String, String> p = new HashMap<>();
		String query = ex.getRequestURI().getRawQuery();
		if (query != null) {
			for (String paar : query.split("&")) {
				int gleich = paar.indexOf('=');
				if (gleich > 0) {
					p.put(paar.substring(0, gleich), URLDecoder.decode(paar.substring(gleich + 1), StandardCharsets.UTF_8));
				}
			}
		}
		return p;
	}

	private static void antworten(HttpExchange ex, int status, String body) throws IOException {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		ex.getResponseHeaders().set("Content-Type", "application/json");
		ex.sendResponseHeaders(status, bytes.length);
		try (OutputStream out = ex.getResponseBody()) {
			out.write(bytes);
		}
	}
}
