package de.zero.ebox.user;

import java.util.List;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Prüft Keycloak-Tokens: Signatur über die JWKS des Realms, Ablauf, Issuer und den ausstellenden Client
 * ({@code azp}). Die JWKS werden beim ersten Token geladen und vom Decoder gecacht.
 */
public class KeycloakJwtPruefung {

	private final KeycloakProperties keycloak;

	private volatile JwtDecoder decoder;

	KeycloakJwtPruefung(KeycloakProperties keycloak) {
		this.keycloak = keycloak;
	}

	public boolean aktiv() {
		return keycloak.angebunden();
	}

	/** @throws UngueltigesJwtException wenn das Token nicht gültig ist */
	public Jwt pruefe(String token) {
		try {
			return decoder().decode(token);
		}
		catch (JwtException e) {
			throw new UngueltigesJwtException(e.getMessage());
		}
	}

	private JwtDecoder decoder() {
		JwtDecoder d = decoder;
		if (d == null) {
			synchronized (this) {
				if (decoder == null) {
					NimbusJwtDecoder nimbus = NimbusJwtDecoder
							.withJwkSetUri(keycloak.realmUrl() + "/protocol/openid-connect/certs").build();
					nimbus.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
							JwtValidators.createDefaultWithIssuer(keycloak.issuer()), erlaubterClient(keycloak.erlaubteClients())));
					decoder = nimbus;
				}
				d = decoder;
			}
		}
		return d;
	}

	private static OAuth2TokenValidator<Jwt> erlaubterClient(List<String> clients) {
		return jwt -> clients.contains(jwt.getClaimAsString("azp")) ? OAuth2TokenValidatorResult.success()
				: OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Client nicht zugelassen", null));
	}
}
