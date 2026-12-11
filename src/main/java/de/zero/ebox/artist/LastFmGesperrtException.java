package de.zero.ebox.artist;

/**
 * Last.fm verweigert den Zugang dauerhaft (Fehler 10 Key ungültig, 26 Key gesperrt, 33 Pro-Abo nötig): kein Grund,
 * es bald wieder zu versuchen. Behandelt wie ein fehlender API-Key, nicht wie eine Störung.
 */
public class LastFmGesperrtException extends RuntimeException {

	public LastFmGesperrtException(String nachricht) {
		super(nachricht);
	}
}
