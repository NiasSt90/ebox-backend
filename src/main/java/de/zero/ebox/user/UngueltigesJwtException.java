package de.zero.ebox.user;

/**
 * Der Request trägt {@code Authorization: Bearer …}, das JWT ist aber ungültig (Signatur, Ablauf, Issuer, Client)
 * oder gehört zu keinem aktiven Drupal-Konto. Antwort: 401.
 *
 * <p>Die Meldung enthält das Token nicht.
 */
public class UngueltigesJwtException extends RuntimeException {

	public UngueltigesJwtException(String grund) {
		super("Ungültiges JWT: " + grund);
	}
}
