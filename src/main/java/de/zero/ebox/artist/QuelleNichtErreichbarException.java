package de.zero.ebox.artist;

/** Deezer oder MusicBrainz hat nicht oder mit einer Störung geantwortet (auch Quota); später noch einmal versuchen. */
public class QuelleNichtErreichbarException extends RuntimeException {

	public QuelleNichtErreichbarException(String nachricht) {
		super(nachricht);
	}

	public QuelleNichtErreichbarException(String nachricht, Throwable ursache) {
		super(nachricht, ursache);
	}
}
