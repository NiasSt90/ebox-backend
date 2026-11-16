package de.zero.ebox.user;

import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Anbindung an Keycloak ({@code ebox.keycloak.*}, Auth-Etappe 3).
 *
 * @param issuer Issuer der Tokens, z. B. {@code https://auth.dj-junkies.de/realms/electrobox}; leer = Keycloak
 *        nicht angebunden (JWTs werden ignoriert, {@code user/login} antwortet mit 503)
 * @param internUrl Realm-URL, unter der ebox-backend Keycloak erreicht (im edge-Netz
 *        {@code http://keycloak:8080/realms/electrobox}); leer = {@link #issuer}
 * @param loginClientId vertraulicher Client mit Direct Grant für {@code user/login}
 * @param loginClientSecret dessen Secret ({@code EBOX_KEYCLOAK_LOGIN_SECRET})
 * @param erlaubteClients Clients ({@code azp}), deren Tokens ebox-backend annimmt
 * @param drupalPasswortUebernehmen Konten ohne Keycloak-Passwort beim Login mit dem alten Drupal-Passwort anmelden
 *        und das Passwort dabei nach Keycloak übernehmen ({@link DrupalPasswortUebernahme}); Standard an
 */
@ConfigurationProperties("ebox.keycloak")
public record KeycloakProperties(@Nullable String issuer, @Nullable String internUrl, @Nullable String loginClientId,
		@Nullable String loginClientSecret, @Nullable List<String> erlaubteClients,
		@Nullable Boolean drupalPasswortUebernehmen) {

	public KeycloakProperties {
		loginClientId = loginClientId == null || loginClientId.isBlank() ? "ebox-backend" : loginClientId;
		erlaubteClients = erlaubteClients == null || erlaubteClients.isEmpty() ? List.of("ebox-frontend", "ebox-backend")
				: List.copyOf(erlaubteClients);
		drupalPasswortUebernehmen = drupalPasswortUebernehmen == null || drupalPasswortUebernehmen;
	}

	public boolean angebunden() {
		return issuer != null && !issuer.isBlank();
	}

	/** Basis für JWKS und Token-Endpunkt: interne URL, sonst Issuer; ohne abschließenden Schrägstrich. */
	String realmUrl() {
		String url = internUrl != null && !internUrl.isBlank() ? internUrl : issuer;
		if (url == null || url.isBlank()) {
			throw new IllegalStateException("ebox.keycloak.issuer fehlt");
		}
		return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
	}

	/** Admin-REST-API des Realms: {@code …/realms/x} → {@code …/admin/realms/x}. */
	String adminUrl() {
		String realm = realmUrl();
		int i = realm.lastIndexOf("/realms/");
		if (i < 0) {
			throw new IllegalStateException("Realm-URL ohne /realms/: " + realm);
		}
		return realm.substring(0, i) + "/admin" + realm.substring(i);
	}
}
