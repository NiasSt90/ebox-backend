package de.zero.ebox;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.json.JsonMapper;

/**
 * Last.fm- und Deezer-Ersatz für Tests: {@code artist.getinfo} kennt die per {@link #artist} angelegten Namen (mit
 * Tags), {@code artist.getsimilar} liefert {@link #aehnliche}, die Deezer-Suche ein Bild in vier Größen.
 */
public final class FakeLastFm {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private final HttpServer server;

	private final Map<String, String> artists = new ConcurrentHashMap<>();

	private final Map<String, List<String>> tags = new ConcurrentHashMap<>();

	private final Map<String, Map<String, Double>> aehnliche = new ConcurrentHashMap<>();

	private volatile boolean gestoert;

	private volatile boolean proErforderlich;

	private final java.util.Set<String> leereBilder = ConcurrentHashMap.newKeySet();

	public FakeLastFm() {
		try {
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
		server.createContext("/2.0/", this::lastFm);
		server.createContext("/search/artist/", ex -> {
			String q = parameter(ex).getOrDefault("q", "");
			String basis = basis() + "/images/artist/abc123/";
			Map<String, Object> treffer = new LinkedHashMap<>();
			treffer.put("name", q);
			treffer.put("picture_small", basis + "56x56-000000-80-0-0.jpg");
			treffer.put("picture_medium", basis + "250x250-000000-80-0-0.jpg");
			treffer.put("picture_big", basis + "500x500-000000-80-0-0.jpg");
			treffer.put("picture_xl", basis + "1000x1000-000000-80-0-0.jpg");
			antworten(ex, 200, MAPPER.writeValueAsString(Map.of("data", artists.containsKey(q.toLowerCase()) ? List.of(treffer) : List.of())));
		});
		server.createContext("/images/artist/", ex -> {
			String pfad = ex.getRequestURI().getPath();
			antworten(ex, 200, leereBilder.contains(pfad.substring(pfad.lastIndexOf('/') + 1)) ? "" : "BILD " + pfad);
		});
		server.start();
	}

	private void lastFm(HttpExchange ex) throws IOException {
		Map<String, String> p = parameter(ex);
		String artist = p.getOrDefault("artist", "");
		if (proErforderlich) {
			antworten(ex, 403, "{\"message\":\"Pro Required - The owner of this API key must have an active Pro subscription to call this method\",\"error\":33}");
			return;
		}
		if (gestoert) {
			antworten(ex, 503, "{\"error\":16,\"message\":\"temporarily unavailable\"}");
			return;
		}
		if (!artists.containsKey(artist.toLowerCase())) {
			antworten(ex, 200, "{\"error\":6,\"message\":\"The artist you supplied could not be found\"}");
			return;
		}
		String name = artists.get(artist.toLowerCase());
		if ("artist.getsimilar".equals(p.get("method"))) {
			List<Map<String, Object>> liste = aehnliche.getOrDefault(artist.toLowerCase(), Map.of()).entrySet().stream()
					.map(e -> Map.<String, Object>of("name", e.getKey(), "match", String.valueOf(e.getValue()))).toList();
			antworten(ex, 200, MAPPER.writeValueAsString(Map.of("similarartists", Map.of("artist", liste))));
			return;
		}
		Map<String, Object> info = new LinkedHashMap<>();
		info.put("name", name);
		info.put("image", List.of(Map.of("#text", "https://lastfm.invalid/a.jpg", "size", "large")));
		info.put("bio", Map.of("content", ""));
		info.put("similar", Map.of("artist", List.of()));
		info.put("tags", Map.of("tag", tags.getOrDefault(artist.toLowerCase(), List.of()).stream()
				.map(t -> Map.of("name", t)).toList()));
		antworten(ex, 200, MAPPER.writeValueAsString(Map.of("artist", info)));
	}

	public String url() {
		return basis() + "/2.0/";
	}

	/** Basis-URL für die Deezer-Suche ({@code ebox.deezer.url}). */
	public String basis() {
		return "http://127.0.0.1:" + server.getAddress().getPort();
	}

	/** Last.fm kennt den Artist (Suche ohne Groß/Klein), Antwort mit dem angegebenen Namen und diesen Tags. */
	public void artist(String name, String... tagNamen) {
		artists.put(name.toLowerCase(), name);
		tags.put(name.toLowerCase(), List.of(tagNamen));
	}

	public void aehnliche(String name, Map<String, Double> treffer) {
		aehnliche.put(name.toLowerCase(), new LinkedHashMap<>(treffer));
	}

	public void gestoert(boolean gestoert) {
		this.gestoert = gestoert;
	}

	/** Last.fm verweigert jeden Aufruf mit HTTP 403 und Fehler 33 (Pro-Abo nötig), wie seit Dezember 2026. */
	public void proErforderlich(boolean proErforderlich) {
		this.proErforderlich = proErforderlich;
	}

	/** Die Deezer-Bilder mit diesem Dateinamen kommen mit HTTP 200, aber leer. */
	public void leeresBild(String dateiname) {
		leereBilder.add(dateiname);
	}

	/** Alles vergessen (zwischen Tests). */
	public void zuruecksetzen() {
		artists.clear();
		tags.clear();
		aehnliche.clear();
		leereBilder.clear();
		gestoert = false;
		proErforderlich = false;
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
