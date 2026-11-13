package de.zero.ebox.legacy;

import de.zero.ebox.user.AktuellerNutzer;

/**
 * Anonymer Aufruf eines Endpunkts, der einen angemeldeten Nutzer verlangt (Auth-Strategie: Zugriff verschärfen;
 * Drupal schrieb anonym unter uid 0). Antwort 403 mit leerem Body.
 */
class AnonymVerbotenException extends RuntimeException {

	AnonymVerbotenException() {
		super(null, null, false, false);
	}

	/** Prüft, dass der Aufrufer angemeldet ist. */
	static void pruefe(AktuellerNutzer nutzer) {
		if (nutzer.istAnonym()) {
			throw new AnonymVerbotenException();
		}
	}
}
