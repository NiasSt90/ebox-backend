package de.zero.ebox.legacy;

/** Pflichtargument fehlt; Drupal antwortet mit 401 und leerem Body (Vertrag, Abschnitt 2.2). */
public class FehlendesArgumentException extends RuntimeException {

	public FehlendesArgumentException(String argument) {
		super("Missing required argument " + argument);
	}
}
