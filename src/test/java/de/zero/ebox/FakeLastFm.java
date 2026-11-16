package de.zero.ebox;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.sun.net.httpserver.HttpServer;

/** Last.fm-Ersatz für Tests: {@code artist.getinfo} kennt die per {@link #artist} angelegten Namen. */
public final class FakeLastFm {

	private final HttpServer server;

	private final Map<String, String> artists = new ConcurrentHashMap<>();

	private volatile boolean gestoert;

	public FakeLastFm() {
		try {
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
		server.createContext("/2.0/", ex -> {
			String artist = "";
			for (String paar : ex.getRequestURI().getRawQuery().split("&")) {
				if (paar.startsWith("artist=")) {
					artist = URLDecoder.decode(paar.substring(7), StandardCharsets.UTF_8);
				}
			}
			String body;
			int status = 200;
			if (gestoert) {
				status = 503;
				body = "{\"error\":16,\"message\":\"temporarily unavailable\"}";
			}
			else if (artists.containsKey(artist.toLowerCase())) {
				body = "{\"artist\":{\"name\":\"" + artists.get(artist.toLowerCase())
						+ "\",\"image\":[{\"#text\":\"https://example.invalid/a.jpg\",\"size\":\"large\"}],"
						+ "\"bio\":{\"content\":\"\"},\"similar\":{\"artist\":[]}}}";
			}
			else {
				body = "{\"error\":6,\"message\":\"The artist you supplied could not be found\"}";
			}
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			ex.getResponseHeaders().set("Content-Type", "application/json");
			ex.sendResponseHeaders(status, bytes.length);
			try (OutputStream out = ex.getResponseBody()) {
				out.write(bytes);
			}
		});
		server.start();
	}

	public String url() {
		return "http://127.0.0.1:" + server.getAddress().getPort() + "/2.0/";
	}

	/** Last.fm kennt den Artist (Suche ohne Groß/Klein), Antwort mit dem angegebenen Namen. */
	public void artist(String name) {
		artists.put(name.toLowerCase(), name);
	}

	public void gestoert(boolean gestoert) {
		this.gestoert = gestoert;
	}
}
