package de.zero.ebox;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Minimaler Keycloak-Ersatz für Tests: JWKS und Token-Endpunkt (Direct Grant) eines Realms, signiert mit einem
 * eigenen RSA-Schlüssel. Konten werden per {@link #konto} angelegt.
 */
public final class FakeKeycloak {

	public static final String SECRET = "test-login-secret";

	public record Konto(String passwort, Integer uid, List<String> rollen) {
	}

	private final HttpServer server;

	private final RSAKey schluessel;

	private final Map<String, Konto> konten = new ConcurrentHashMap<>();

	private volatile boolean verfuegbar = true;

	public FakeKeycloak() {
		try {
			schluessel = new RSAKeyGenerator(2048).keyID("test").generate();
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		}
		catch (IOException | JOSEException e) {
			throw new IllegalStateException(e);
		}
		server.createContext("/realms/test/protocol/openid-connect/certs",
				ex -> antworten(ex, 200, new JWKSet(schluessel.toPublicJWK()).toString()));
		server.createContext("/realms/test/protocol/openid-connect/token", this::token);
		server.start();
	}

	public String issuer() {
		return "http://127.0.0.1:" + server.getAddress().getPort() + "/realms/test";
	}

	public void konto(String name, String passwort, Integer uid, String... rollen) {
		konten.put(name, new Konto(passwort, uid, List.of(rollen)));
	}

	public void verfuegbar(boolean verfuegbar) {
		this.verfuegbar = verfuegbar;
	}

	/** Signiertes Access-Token wie von Keycloak; {@code uid} null lässt den Claim weg. */
	public String token(String issuer, String azp, Integer uid, Instant ablauf, String... rollen) {
		JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder().issuer(issuer).subject(UUID.randomUUID().toString())
				.audience("account").claim("azp", azp).issueTime(new Date()).expirationTime(Date.from(ablauf))
				.claim("realm_access", Map.of("roles", List.of(rollen)));
		if (uid != null) {
			claims.claim("uid", uid);
		}
		try {
			SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), claims.build());
			jwt.sign(new RSASSASigner(schluessel));
			return jwt.serialize();
		}
		catch (JOSEException e) {
			throw new IllegalStateException(e);
		}
	}

	public String token(Integer uid, String... rollen) {
		return token(issuer(), "ebox-frontend", uid, Instant.now().plusSeconds(300), rollen);
	}

	private void token(HttpExchange ex) throws IOException {
		if (!verfuegbar) {
			antworten(ex, 502, "");
			return;
		}
		Map<String, String> f = formular(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
		if (!"ebox-backend".equals(f.get("client_id")) || !SECRET.equals(f.get("client_secret"))) {
			antworten(ex, 401, "{\"error\":\"unauthorized_client\"}");
			return;
		}
		Konto konto = konten.get(f.getOrDefault("username", "").toLowerCase());
		if (konto == null || !konto.passwort().equals(f.get("password"))) {
			antworten(ex, 401, "{\"error\":\"invalid_grant\",\"error_description\":\"Invalid user credentials\"}");
			return;
		}
		String token = token(issuer(), "ebox-backend", konto.uid(), Instant.now().plusSeconds(300),
				konto.rollen().toArray(String[]::new));
		antworten(ex, 200, "{\"access_token\":\"" + token + "\",\"token_type\":\"Bearer\",\"expires_in\":300}");
	}

	private static Map<String, String> formular(String body) {
		Map<String, String> felder = new HashMap<>();
		for (String paar : body.split("&")) {
			int gleich = paar.indexOf('=');
			if (gleich > 0) {
				felder.put(URLDecoder.decode(paar.substring(0, gleich), StandardCharsets.UTF_8),
						URLDecoder.decode(paar.substring(gleich + 1), StandardCharsets.UTF_8));
			}
		}
		return felder;
	}

	private static void antworten(HttpExchange ex, int status, String body) throws IOException {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		ex.getResponseHeaders().set("Content-Type", "application/json");
		ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
		try (OutputStream out = ex.getResponseBody()) {
			out.write(bytes);
		}
	}
}
