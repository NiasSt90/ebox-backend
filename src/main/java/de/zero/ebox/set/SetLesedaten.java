package de.zero.ebox.set;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * Alles, was zum Anzeigen eines Sets gelesen wird, aus Sicht eines bestimmten Nutzers (Bookmark,
 * eigener Vote, zuletzt gehört). Entspricht dem, was Drupal per {@code node_load} samt
 * {@code mischungxl_load} zusammenträgt – ohne die Form der Legacy-API.
 *
 * @param nid Node-ID
 * @param vid aktuelle Revision ({@code node.vid}); an ihr hängen die Begriffe
 * @param typ Drupal-Node-Typ; Sets haben {@code mischungxl}
 * @param uid Eigentümer
 * @param eigentuemerName Name des Eigentümers
 * @param status 1 aktiv, 0 deaktiviert
 * @param erstellt {@code node.created} (Unix-Sekunden)
 * @param geaendert {@code node.changed} (Unix-Sekunden)
 * @param begriffe Genres und Tags, sortiert nach Vokabular-Gewicht, Begriff-Gewicht, Name
 * @param set Set-Daten; {@code null}, wenn die Node kein Set ist
 */
public record SetLesedaten(int nid, int vid, String typ, int uid, String eigentuemerName, int status, long erstellt,
		long geaendert, List<Begriff> begriffe, @Nullable SetDaten set) {

	/**
	 * @param setErstellt {@code mischungxl_nodes.setcreated}, roh (Werte unter 10000 bedeuten „unbekannt“)
	 * @param artists Artists aus {@code artistnids} in gespeicherter Reihenfolge (Haupt-DJ vorn), ohne Dubletten
	 * @param gemerkt Bookmark des Nutzers
	 * @param zuletztGehoert letzte Play-Meldung des Nutzers
	 * @param playsGesamt Plays aller Nutzer, die älter als die Mindestpause sind
	 * @param playsEigene Plays des Nutzers, die älter als die Mindestpause sind
	 * @param votes Votes mit vorhandenem Nutzer, Reihenfolge undefiniert
	 * @param meinVote Vote des Nutzers (auch uid 0 für anonym)
	 * @param voteSchnitt Durchschnitt aller Votes (exakt), {@code null} ohne Votes
	 * @param voteAnzahl Anzahl aller Votes
	 * @param tracks nach Position sortiert
	 * @param kommentare neueste zuerst, nach der übergebenen {@link KommentarSicht}
	 */
	public record SetDaten(@Nullable Integer setErstellt, @Nullable String fulltitle, @Nullable String replacetitle,
			List<ArtistKurz> artists, boolean gemerkt, @Nullable Integer zuletztGehoert, int playsGesamt,
			int playsEigene, List<Vote> votes, @Nullable Integer meinVote, @Nullable BigDecimal voteSchnitt,
			long voteAnzahl, List<Track> tracks, List<Kommentar> kommentare) {

		private static final Pattern PLATZHALTER = Pattern.compile("\\$\\{[0-9]+}");

		/**
		 * Titel zum Anzeigen: {@code replacetitle} mit den Platzhaltern {@code ${<artistnid>}} durch
		 * Artist-Namen ersetzt; bleibt ein Platzhalter übrig oder ist das Ergebnis leer, gilt
		 * {@code fulltitle} (Drupal: {@code get_title($node, FALSE)}).
		 */
		public @Nullable String anzeigetitel() {
			String titel = replacetitle == null ? "" : replacetitle;
			for (ArtistKurz artist : artists) {
				if (artist.titel() != null) {
					titel = titel.replace("${" + artist.nid() + "}", artist.titel());
				}
			}
			if (titel.isEmpty() || PLATZHALTER.matcher(titel).find()) {
				return fulltitle;
			}
			return titel;
		}

		/** Gesamtdauer aller Tracks in Sekunden. */
		public long dauer() {
			return tracks.stream().mapToLong(t -> t.dauer() == null ? 0 : t.dauer()).sum();
		}
	}

	/** Begriff aus {@code term_data} samt Gewicht seines Vokabulars. */
	public record Begriff(int tid, int vid, String name, @Nullable String beschreibung, int gewicht,
			int vokabularGewicht) {
	}

	/**
	 * Artist eines Sets.
	 *
	 * @param vorhanden ob die Artist-Node existiert; sonst sind alle übrigen Felder {@code null}
	 * @param titel {@code node.title} der Artist-Node
	 */
	public record ArtistKurz(int nid, boolean vorhanden, @Nullable Integer djid, @Nullable String titel,
			@Nullable String land, @Nullable Integer lastfmZeitstempel) {
	}

	public record Vote(int uid, String name, int vote, int zeitstempel) {
	}

	/**
	 * Track aus {@code mischungxl_nodes_tracks}.
	 *
	 * @param pfadRelativ Pfad relativ zum Storage
	 * @param artists Artists des Tracks, wie gespeichert ({@code ", "}-getrennt)
	 */
	public record Track(int pos, @Nullable String pfadRelativ, @Nullable String downloadname, @Nullable Integer groesse,
			@Nullable Integer dauer, @Nullable Integer frequenz, @Nullable Integer bitrate, @Nullable String modus,
			@Nullable String artists, @Nullable String titel) {
	}

	/** Kommentar ohne IP-Adresse und Mail (Datenleck in Drupal, wird nicht ausgeliefert). */
	public record Kommentar(int cid, int pid, int nid, int uid, String betreff, String text, int zeitstempel, int status,
			int format, String thread, @Nullable String name, @Nullable String homepage) {
	}

	/**
	 * Welche Kommentare der Nutzer sieht.
	 *
	 * @param alleStatus auch unveröffentlichte (Recht „administer comments“); sonst nur veröffentlichte
	 * @param hoechstens höchstens so viele je Set
	 */
	public record KommentarSicht(boolean alleStatus, int hoechstens) {
	}
}
