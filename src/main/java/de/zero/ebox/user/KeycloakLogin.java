package de.zero.ebox.user;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Optional;

import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import org.springframework.security.oauth2.jwt.Jwt;

import tools.jackson.databind.JsonNode;

/**
 * Prüft Name und Passwort per Direct Grant (Resource Owner Password Credentials) am Client
 * {@link KeycloakProperties#loginClientId()}; liefert das geprüfte Access-Token.
 */
public class KeycloakLogin {

	private final KeycloakProperties keycloak;

	private final KeycloakJwtPruefung pruefung;

	private final DrupalPasswortUebernahme uebernahme;

	private final RestClient client;

	KeycloakLogin(KeycloakProperties keycloak, KeycloakJwtPruefung pruefung, DrupalPasswortUebernahme uebernahme) {
		this.keycloak = keycloak;
		this.pruefung = pruefung;
		this.uebernahme = uebernahme;
		// java.net.http statt HttpURLConnection: liefert auch bei 401 den Body (Fehlerart von Keycloak)
		JdkClientHttpRequestFactory zeitlimits = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
		zeitlimits.setReadTimeout(Duration.ofSeconds(10));
		this.client = RestClient.builder().requestFactory(zeitlimits).build();
	}

	/**
	 * Hat das Konto in Keycloak noch kein Passwort, gilt einmalig das Drupal-Passwort und wird dabei übernommen
	 * ({@link DrupalPasswortUebernahme}).
	 *
	 * @return Token bei richtigen Zugangsdaten; leer bei falschen Zugangsdaten oder nicht nutzbarem Konto (gesperrt,
	 *         ausstehende Aktion)
	 * @throws KeycloakNichtErreichbarException wenn Keycloak nicht angebunden ist, nicht antwortet oder unerwartet
	 */
	public Optional<Jwt> anmelden(String name, String passwort) {
		if (!keycloak.angebunden()) {
			throw new KeycloakNichtErreichbarException("Keycloak ist nicht angebunden (ebox.keycloak.issuer)");
		}
		Optional<Jwt> jwt = directGrant(name, passwort);
		if (jwt.isEmpty() && uebernahme.uebernehmen(name, passwort)) {
			jwt = directGrant(name, passwort);
		}
		return jwt;
	}

	private Optional<Jwt> directGrant(String name, String passwort) {
		MultiValueMap<String, String> formular = new LinkedMultiValueMap<>();
		formular.add("grant_type", "password");
		formular.add("client_id", keycloak.loginClientId());
		formular.add("client_secret", keycloak.loginClientSecret() == null ? "" : keycloak.loginClientSecret());
		formular.add("username", name);
		formular.add("password", passwort);
		formular.add("scope", "openid");
		try {
			return client.post().uri(keycloak.realmUrl() + "/protocol/openid-connect/token")
					.contentType(MediaType.APPLICATION_FORM_URLENCODED).body(formular)
					.exchange((request, response) -> {
						HttpStatusCode status = response.getStatusCode();
						if (status.value() == 400 || status.value() == 401) {
							JsonNode fehler = response.bodyTo(JsonNode.class);
							String art = fehler == null ? "" : fehler.path("error").asString("");
							if ("invalid_grant".equals(art) || "invalid_request".equals(art)) {
								// falsches Passwort, unbekannt, gesperrt, Konto nicht eingerichtet
								return Optional.<Jwt>empty();
							}
							throw new KeycloakNichtErreichbarException("Direct Grant abgelehnt: " + art);
						}
						if (!status.is2xxSuccessful()) {
							throw new KeycloakNichtErreichbarException("Keycloak antwortet mit " + status.value());
						}
						JsonNode antwort = response.bodyTo(JsonNode.class);
						String token = antwort == null ? "" : antwort.path("access_token").asString("");
						if (token.isEmpty()) {
							throw new KeycloakNichtErreichbarException("Antwort ohne access_token");
						}
						return Optional.of(pruefung.pruefe(token));
					});
		}
		catch (RestClientException e) {
			throw new KeycloakNichtErreichbarException("Keycloak nicht erreichbar", e);
		}
	}
}
