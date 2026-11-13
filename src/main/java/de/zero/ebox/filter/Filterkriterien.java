package de.zero.ebox.filter;

import java.util.List;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

/**
 * Kriterien eines {@code Filters} (Glossar), wie Drupal sie in {@code RestFilterParams} hält und in
 * {@code listsets_search_create_query} auswertet. Jedes Feld kann fehlen ({@code null}); fehlende Felder
 * schränken nicht ein. Parameternamen der Legacy-API in Klammern.
 *
 * @param titelsuche ({@code s}) Teilstring in Titel, Volltitel, Artist-Namen und -Aliasen; {@code /regex/}
 *        als Regulärer Ausdruck. Leer oder {@code "0"} schränkt nicht ein (PHP-Wahrheitswert).
 * @param titelAusschluss ({@code ns}) wie {@code titelsuche}, ausgeschlossen, nur Titel und Volltitel
 * @param genres ({@code genre[]}) tids; Genre- und Tag-Vokabular getrennt UND, innerhalb ODER, mit Unterbegriffen
 * @param genresNegiert ({@code not_genre}) kehrt {@code genres} um
 * @param genreAusschluss ({@code genreexclude[]}) tids samt Unterbegriffen, ausgeschlossen
 * @param artistnids ({@code djs[]}, dort als djids) Sets mit mindestens einem dieser Artists; leer = keine
 *        Treffer
 * @param uploader ({@code uid[]}) Eigentümer der Sets
 * @param basisfilter ({@code votings}) 0–13, siehe {@link Basisfilter}
 * @param gemerkt ({@code bookmarked}) nur mit eigenem Bookmark
 * @param gehoert ({@code lastheard}) nur selbst gehörte, sortiert nach zuletzt gehört
 * @param ungehoert ({@code notheard}) nur nie selbst gehörte
 * @param unbewertet ({@code notvoted}) nur ohne eigene Vote
 * @param score ({@code score}) nur mit Score, sortiert nach Score
 * @param eigeneVotes ({@code myvotes[]}) 0 = nicht bewertet, 1–5 = eigene Vote; andere Werte zählen nicht
 * @param setsProArtist ({@code entriesperartist}) höchstens so viele Sets je erstem Artist, die mit dem
 *        höchsten Score
 * @param ohneArtistsBewertetSeitTagen ({@code ignore_entries_from_artists_voted_last_x_days})
 * @param ohneArtistsGehoertSeitTagen ({@code ignore_entries_from_artists_listened_last_x_days})
 */
public record Filterkriterien(@Nullable String titelsuche, @Nullable String titelAusschluss,
		@Nullable List<Integer> genres, @Nullable Boolean genresNegiert, @Nullable List<Integer> genreAusschluss,
		@Nullable List<Integer> artistnids, @Nullable List<Long> uploader, @Nullable Integer basisfilter,
		@Nullable Boolean gemerkt, @Nullable Boolean gehoert, @Nullable Boolean ungehoert, @Nullable Boolean unbewertet,
		@Nullable Boolean score, @Nullable List<Integer> eigeneVotes, @Nullable Integer setsProArtist,
		@Nullable Integer ohneArtistsBewertetSeitTagen, @Nullable Integer ohneArtistsGehoertSeitTagen) {

	public static final Filterkriterien KEINE = new Filterkriterien(null, null, null, null, null, null, null, null,
			null, null, null, null, null, null, null, null, null);

	/**
	 * Diese Kriterien, überschrieben von allen in {@code andere} gesetzten Feldern – so wirken explizite
	 * Parameter auf einen gespeicherten Filter ({@code RestFilterParams::merge}).
	 */
	public Filterkriterien ueberschriebenVon(Filterkriterien andere) {
		return new Filterkriterien(
				waehle(andere, Filterkriterien::titelsuche), waehle(andere, Filterkriterien::titelAusschluss),
				waehle(andere, Filterkriterien::genres), waehle(andere, Filterkriterien::genresNegiert),
				waehle(andere, Filterkriterien::genreAusschluss), waehle(andere, Filterkriterien::artistnids),
				waehle(andere, Filterkriterien::uploader), waehle(andere, Filterkriterien::basisfilter),
				waehle(andere, Filterkriterien::gemerkt), waehle(andere, Filterkriterien::gehoert),
				waehle(andere, Filterkriterien::ungehoert), waehle(andere, Filterkriterien::unbewertet),
				waehle(andere, Filterkriterien::score), waehle(andere, Filterkriterien::eigeneVotes),
				waehle(andere, Filterkriterien::setsProArtist), waehle(andere, Filterkriterien::ohneArtistsBewertetSeitTagen),
				waehle(andere, Filterkriterien::ohneArtistsGehoertSeitTagen));
	}

	private <T> @Nullable T waehle(Filterkriterien andere, Function<Filterkriterien, @Nullable T> feld) {
		T wert = feld.apply(andere);
		return wert != null ? wert : feld.apply(this);
	}

	boolean ist(@Nullable Boolean wert) {
		return Boolean.TRUE.equals(wert);
	}

	boolean groesserNull(@Nullable Integer wert) {
		return wert != null && wert > 0;
	}

	/** Basisfilter ({@code votings}, {@code MXL/includes/constants.php}). */
	static final class Basisfilter {

		static final int ALLE = 0;

		static final int UNBEWERTET_VON_ALLEN = 1;

		static final int SELBST_BEWERTET = 2;

		static final int NUR_FREMD_BEWERTET = 3;

		static final int MEINE_BEST_OF = 4;

		static final int FREMDE_BEST_OF = 5;

		static final int MEINE_DJ_FAVORITEN = 6;

		static final int MEINE_GOLDMINE = 7;

		static final int MANITOBA_DJ_FAVORITEN = 8;

		static final int MANITOBA_GOLDMINE = 9;

		static final int UNBEWERTETE_DJS = 11;

		static final int NEU_GUT_BEWERTET = 12;

		static final int ZU_LOESCHEN = 13;

		private Basisfilter() {
		}
	}
}
