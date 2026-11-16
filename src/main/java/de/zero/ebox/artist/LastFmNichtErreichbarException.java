package de.zero.ebox.artist;

/** Last.fm hat nicht oder mit einer Störung geantwortet; später noch einmal versuchen. */
public class LastFmNichtErreichbarException extends RuntimeException {

	public LastFmNichtErreichbarException(String nachricht) {
		super(nachricht);
	}

	public LastFmNichtErreichbarException(String nachricht, Throwable ursache) {
		super(nachricht, ursache);
	}
}
