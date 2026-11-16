package de.zero.ebox.user;

import static de.zero.ebox.db.legacy.Tables.USERS;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

import org.jooq.DSLContext;
import org.jooq.Record2;
import org.jooq.impl.DSL;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Übernimmt beim Login das alte Drupal-Passwort nach Keycloak, solange das Keycloak-Konto noch keines hat (E5, statt
 * reiner Reset-Mails): Der Import legt die Konten ohne Passwort an, wer die Mail nicht nutzt, käme sonst nach S5 nicht
 * mehr hinein.
 * <p>
 * Ablauf: Name und Passwort gegen {@code users.pass} prüfen ({@code md5} wie Drupal 6, nur aktive Konten), das
 * Keycloak-Konto über das Attribut {@code uid} suchen und, wenn es aktiv ist, kein Passwort hat und nicht wegen
 * Fehlversuchen gesperrt ist, den Hash als PBKDF2-Credential schreiben. Als Hash, damit Keycloaks Passwortregeln (z. B.
 * Mindestlänge) alte Passwörter nicht abweisen; Keycloak rechnet beim nächsten Login auf seinen Standard um. Hat das
 * Konto schon ein Passwort, gilt nur noch das.
 * <p>
 * Zugriff auf die Admin-API über den Service-Account des Clients ebox-backend (Rollen {@code view-users},
 * {@code manage-users} von {@code realm-management}, gesetzt von {@code scripts/keycloak.sh realm}).
 */
public class DrupalPasswortUebernahme {

	private static final Logger log = LoggerFactory.getLogger(DrupalPasswortUebernahme.class);

	/** Keycloaks Vorgabe für pbkdf2-sha512. */
	private static final int ITERATIONEN = 210_000;

	private static final SecureRandom ZUFALL = new SecureRandom();

	private final KeycloakProperties keycloak;

	private final DSLContext dsl;

	private final RestClient client;

	private final JsonMapper mapper = JsonMapper.builder().build();

	private @Nullable String adminToken;

	private Instant adminTokenBis = Instant.EPOCH;

	DrupalPasswortUebernahme(KeycloakProperties keycloak, DSLContext dsl) {
		this.keycloak = keycloak;
		this.dsl = dsl;
		JdkClientHttpRequestFactory zeitlimits = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
		zeitlimits.setReadTimeout(Duration.ofSeconds(10));
		this.client = RestClient.builder().requestFactory(zeitlimits).build();
	}

	/**
	 * @return true, wenn das Passwort jetzt in Keycloak gesetzt ist (Direct Grant erneut versuchen)
	 * @throws KeycloakNichtErreichbarException wenn das Drupal-Passwort stimmt, Keycloak aber nicht mitspielt
	 */
	boolean uebernehmen(String name, String passwort) {
		if (!Boolean.TRUE.equals(keycloak.drupalPasswortUebernehmen())) {
			return false;
		}
		Optional<Integer> uid = drupalKonto(name, passwort);
		if (uid.isEmpty()) {
			return false;
		}
		try {
			Optional<String> id = keycloakKontoOhnePasswort(uid.get());
			if (id.isEmpty()) {
				return false;
			}
			put("/users/" + id.get(), Map.of("credentials", List.of(pbkdf2(passwort))));
			log.info("Drupal-Passwort nach Keycloak übernommen: uid {}", uid.get());
			return true;
		}
		catch (RestClientException e) {
			adminTokenVergessen();
			throw new KeycloakNichtErreichbarException("Passwortübernahme: Keycloak-Admin-API nicht nutzbar", e);
		}
	}

	/** {@code user_authenticate()} von Drupal 6: Name ohne Groß/Klein, {@code pass = md5(passwort)}, nicht gesperrt. */
	private Optional<Integer> drupalKonto(String name, String passwort) {
		byte[] erwartet = HexFormat.of().formatHex(md5(passwort)).getBytes(StandardCharsets.US_ASCII);
		for (Record2<Integer, String> konto : dsl.select(USERS.UID, USERS.PASS).from(USERS)
				.where(USERS.UID.gt(0), USERS.STATUS.eq((short) 1), DSL.lower(USERS.NAME).eq(DSL.lower(DSL.val(name))))
				.fetch()) {
			String pass = konto.value2();
			if (pass != null && MessageDigest.isEqual(erwartet, pass.toLowerCase().getBytes(StandardCharsets.US_ASCII))) {
				return Optional.of(konto.value1());
			}
		}
		return Optional.empty();
	}

	/** Keycloak-ID des aktiven, nicht gesperrten Kontos mit dieser uid, falls es noch kein Passwort hat. */
	private Optional<String> keycloakKontoOhnePasswort(int uid) {
		List<String> treffer = new ArrayList<>();
		JsonNode liste = get("/users?q=uid:" + uid + "&exact=true&briefRepresentation=false&max=2");
		for (JsonNode konto : liste) {
			if (String.valueOf(uid).equals(konto.path("attributes").path("uid").path(0).asString(""))) {
				if (!konto.path("enabled").asBoolean(false)) {
					return Optional.empty();
				}
				treffer.add(konto.path("id").asString());
			}
		}
		if (treffer.size() != 1) {
			if (treffer.size() > 1) {
				log.warn("Passwortübernahme: mehrere Keycloak-Konten mit uid {}", uid);
			}
			return Optional.empty();
		}
		String id = treffer.getFirst();
		for (JsonNode credential : get("/users/" + id + "/credentials")) {
			if ("password".equals(credential.path("type").asString(""))) {
				return Optional.empty();
			}
		}
		// Keycloaks Sperre nach Fehlversuchen gilt auch für den Weg über Drupal
		if (get("/attack-detection/brute-force/users/" + id).path("disabled").asBoolean(false)) {
			return Optional.empty();
		}
		return Optional.of(id);
	}

	/** Credential wie beim Import ({@code secretData}/{@code credentialData} als JSON-Text). */
	private Map<String, Object> pbkdf2(String passwort) {
		byte[] salz = new byte[16];
		ZUFALL.nextBytes(salz);
		byte[] hash;
		try {
			PBEKeySpec spec = new PBEKeySpec(passwort.toCharArray(), salz, ITERATIONEN, 512);
			hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512").generateSecret(spec).getEncoded();
			spec.clearPassword();
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
		Base64.Encoder b64 = Base64.getEncoder();
		Map<String, Object> secret = new LinkedHashMap<>();
		secret.put("value", b64.encodeToString(hash));
		secret.put("salt", b64.encodeToString(salz));
		secret.put("additionalParameters", Map.of());
		Map<String, Object> daten = new LinkedHashMap<>();
		daten.put("hashIterations", ITERATIONEN);
		daten.put("algorithm", "pbkdf2-sha512");
		daten.put("additionalParameters", Map.of());
		Map<String, Object> credential = new LinkedHashMap<>();
		credential.put("type", "password");
		credential.put("temporary", false);
		credential.put("secretData", mapper.writeValueAsString(secret));
		credential.put("credentialData", mapper.writeValueAsString(daten));
		return credential;
	}

	private JsonNode get(String pfad) {
		JsonNode antwort = client.get().uri(URI.create(keycloak.adminUrl() + pfad))
				.headers(h -> h.setBearerAuth(adminToken())).retrieve().body(JsonNode.class);
		if (antwort == null) {
			throw new KeycloakNichtErreichbarException("Leere Antwort der Admin-API: " + pfad);
		}
		return antwort;
	}

	private void put(String pfad, Object body) {
		client.put().uri(URI.create(keycloak.adminUrl() + pfad)).headers(h -> h.setBearerAuth(adminToken()))
				.contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toBodilessEntity();
	}

	/** Token des Service-Accounts (Client Credentials), bis kurz vor Ablauf wiederverwendet. */
	private synchronized String adminToken() {
		if (adminToken != null && Instant.now().isBefore(adminTokenBis)) {
			return adminToken;
		}
		MultiValueMap<String, String> formular = new LinkedMultiValueMap<>();
		formular.add("grant_type", "client_credentials");
		// Audience der Admin-API (Keycloak ≥ 26.6 weist Tokens ohne sie mit 401 ab)
		formular.add("scope", "kc-admin-api");
		formular.add("client_id", keycloak.loginClientId());
		formular.add("client_secret", keycloak.loginClientSecret() == null ? "" : keycloak.loginClientSecret());
		JsonNode antwort = client.post().uri(keycloak.realmUrl() + "/protocol/openid-connect/token")
				.contentType(MediaType.APPLICATION_FORM_URLENCODED).body(formular).retrieve().body(JsonNode.class);
		String token = antwort == null ? "" : antwort.path("access_token").asString("");
		if (token.isEmpty()) {
			throw new KeycloakNichtErreichbarException("Client Credentials ohne access_token");
		}
		adminToken = token;
		adminTokenBis = Instant.now().plusSeconds(Math.max(0, antwort.path("expires_in").asLong(60) - 30));
		return token;
	}

	private synchronized void adminTokenVergessen() {
		adminToken = null;
	}

	private static byte[] md5(String passwort) {
		try {
			return MessageDigest.getInstance("MD5").digest(passwort.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
