package de.zero.ebox.user;

/** Keycloak antwortet nicht oder unerwartet; der Login kann nicht geprüft werden (503). */
public class KeycloakNichtErreichbarException extends RuntimeException {

	public KeycloakNichtErreichbarException(String meldung, Throwable ursache) {
		super(meldung, ursache);
	}

	public KeycloakNichtErreichbarException(String meldung) {
		super(meldung);
	}
}
