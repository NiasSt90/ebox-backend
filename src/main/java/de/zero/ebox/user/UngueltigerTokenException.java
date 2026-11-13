package de.zero.ebox.user;

/**
 * Der Request trägt einen Parameter {@code token}, der zu keinem berechtigten Nutzer passt, und es
 * gibt keine gültige Session.
 *
 * <p>Drupal (tokenauth, {@code tokenauth_init}) bricht in diesem Fall mit {@code 403 Access denied}
 * ab, auch bei leerem {@code ?token=}. Wie die Legacy-API diese 403 im Detail ausliefert, regelt die
 * Adapter-Schicht {@code de.zero.ebox.legacy} in späteren Tickets.
 *
 * <p>Die Meldung enthält den Token bewusst nicht, damit er in keinem Log landet.
 */
public class UngueltigerTokenException extends RuntimeException {

	public UngueltigerTokenException() {
		super("Ungültiger Token (Drupal antwortet mit 403)");
	}
}
