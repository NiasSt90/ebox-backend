package de.zero.ebox;

import java.io.IOException;
import java.io.OutputStream;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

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

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Minimaler Keycloak-Ersatz für Tests: JWKS und Token-Endpunkt (Direct Grant, Client Credentials) eines Realms,
 * signiert mit einem eigenen RSA-Schlüssel, dazu die Admin-Aufrufe der Passwortübernahme. Konten werden per
 * {@link #konto} bzw. {@link #kontoOhnePasswort} angelegt.
 */
public final class FakeKeycloak {

	public static final String SECRET = "test-login-secret";

	/** Konto; {@code passwort} bzw. ein übernommener PBKDF2-Hash, beides null = kein Passwort. */
	public static final class Konto {

		final String name;

		volatile String passwort;

		final Integer uid;

		final List<String> rollen;

		volatile boolean gesperrt;

		volatile JsonNode credential;

		Konto(String name, String passwort, Integer uid, List<String> rollen) {
			this.name = name;
			this.passwort = passwort;
			this.uid = uid;
			this.rollen = rollen;
		}

		public boolean hatPasswort() {
			return passwort != null || credential != null;
		}

		public void gesperrt(boolean gesperrt) {
			this.gesperrt = gesperrt;
		}

		boolean pruefe(String eingabe) {
			if (passwort != null) {
				return passwort.equals(eingabe);
			}
			if (credential == null || eingabe == null) {
				return false;
			}
			JsonNode secret = MAPPER.readTree(credential.path("secretData").asString());
			JsonNode daten = MAPPER.readTree(credential.path("credentialData").asString());
			if (!"pbkdf2-sha512".equals(daten.path("algorithm").asString())) {
				return false;
			}
			try {
				byte[] hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512").generateSecret(new PBEKeySpec(
						eingabe.toCharArray(), Base64.getDecoder().decode(secret.path("salt").asString()),
						daten.path("hashIterations").asInt(), 512)).getEncoded();
				return MessageDigest.isEqual(hash, Base64.getDecoder().decode(secret.path("value").asString()));
			}
			catch (GeneralSecurityException e) {
				throw new IllegalStateException(e);
			}
		}
	}

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private final Set<String> adminTokens = ConcurrentHashMap.newKeySet();

	private volatile boolean serviceAccount = true;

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
		server.createContext("/admin/realms/test/", this::admin);
		server.start();
	}

	public String issuer() {
		return "http://127.0.0.1:" + server.getAddress().getPort() + "/realms/test";
	}

	public Konto konto(String name, String passwort, Integer uid, String... rollen) {
		Konto konto = new Konto(name, passwort, uid, List.of(rollen));
		konten.put(name, konto);
		return konto;
	}

	/** Wie nach dem Import aus Drupal: Konto mit uid, aber ohne Passwort. */
	public Konto kontoOhnePasswort(String name, Integer uid, String... rollen) {
		return konto(name, null, uid, rollen);
	}

	/** false: Client Credentials klappen, die Admin-API antwortet aber 403 (Service-Account ohne Rollen). */
	public void serviceAccount(boolean berechtigt) {
		this.serviceAccount = berechtigt;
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
		if ("client_credentials".equals(f.get("grant_type"))) {
			String admin = "admin-" + UUID.randomUUID();
			adminTokens.add(admin);
			antworten(ex, 200, "{\"access_token\":\"" + admin + "\",\"token_type\":\"Bearer\",\"expires_in\":300}");
			return;
		}
		Konto konto = konten.get(f.getOrDefault("username", "").toLowerCase());
		if (konto == null || konto.gesperrt || !konto.pruefe(f.get("password"))) {
			antworten(ex, 401, "{\"error\":\"invalid_grant\",\"error_description\":\"Invalid user credentials\"}");
			return;
		}
		String token = token(issuer(), "ebox-backend", konto.uid, Instant.now().plusSeconds(300),
				konto.rollen.toArray(String[]::new));
		antworten(ex, 200, "{\"access_token\":\"" + token + "\",\"token_type\":\"Bearer\",\"expires_in\":300}");
	}

	/** Die Admin-Aufrufe von DrupalPasswortUebernahme; Konto-ID = Name. */
	private void admin(HttpExchange ex) throws IOException {
		String auth = ex.getRequestHeaders().getFirst("Authorization");
		if (auth == null || !adminTokens.contains(auth.replaceFirst("^Bearer ", ""))) {
			antworten(ex, 401, "");
			return;
		}
		if (!serviceAccount) {
			antworten(ex, 403, "{\"error\":\"unknown_error\"}");
			return;
		}
		String pfad = ex.getRequestURI().getPath().substring("/admin/realms/test".length());
		String methode = ex.getRequestMethod();
		if ("GET".equals(methode) && "/users".equals(pfad)) {
			String q = formular(ex.getRequestURI().getRawQuery()).getOrDefault("q", "");
			List<Map<String, Object>> liste = konten.values().stream()
					.filter(k -> k.uid != null && q.equals("uid:" + k.uid))
					.map(k -> Map.<String, Object>of("id", k.name, "username", k.name, "enabled", true,
							"attributes", Map.of("uid", List.of(String.valueOf(k.uid)))))
					.toList();
			antworten(ex, 200, MAPPER.writeValueAsString(liste));
			return;
		}
		String[] teile = pfad.split("/");
		Konto konto = teile.length > 2 ? konten.get(teile[teile.length - (pfad.endsWith("/credentials") ? 2 : 1)]) : null;
		if (konto == null) {
			antworten(ex, 404, "");
		}
		else if ("GET".equals(methode) && pfad.endsWith("/credentials")) {
			antworten(ex, 200, konto.hatPasswort() ? "[{\"type\":\"password\"}]" : "[]");
		}
		else if ("GET".equals(methode) && pfad.startsWith("/attack-detection/brute-force/users/")) {
			antworten(ex, 200, "{\"disabled\":" + konto.gesperrt + "}");
		}
		else if ("PUT".equals(methode) && pfad.startsWith("/users/")) {
			JsonNode body = MAPPER.readTree(ex.getRequestBody().readAllBytes());
			konto.credential = body.path("credentials").path(0);
			antworten(ex, 204, "");
		}
		else {
			antworten(ex, 405, "");
		}
	}

	private static Map<String, String> formular(String body) {
		Map<String, String> felder = new HashMap<>();
		if (body == null) {
			return felder;
		}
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
