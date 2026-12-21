package de.zero.ebox.set;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jooq.DSLContext;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import de.zero.ebox.artist.ArtistAnlage;
import de.zero.ebox.artist.ArtistErkennung;
import de.zero.ebox.artist.ArtistQuelle;
import de.zero.ebox.node.PhpText;

/**
 * Set-Aufbereitung: leitet die Set-Daten aus dem Titel ab wie Drupals {@code mischungxl_node_preprocess} – Datum
 * erkennen, Titel bereinigen, Artist-Erkennung (bei unbekanntem Artist-Muster mit Last.fm-Prüfung und neuem Artist),
 * Titel aus den Artists bilden, Genres vom Artist übernehmen. Schreibt selbst nur neue Artists; das Set schreibt der
 * Aufrufer.
 * <p>
 * Abweichungen von Drupal (E6-Spec): {@code artistdetection_disabled} wirkt wirklich (in Drupal greift der strikte
 * Vergleich nie); ist Last.fm nicht erreichbar, meldet das Ergebnis {@link Ergebnis#artistErkennungOffen()}, damit der
 * Aufrufer {@code need_update} stehen lässt.
 */
@Service
@EnableConfigurationProperties(SetProperties.class)
public class SetAufbereitung {

	/**
	 * @param titel aktueller Titel ({@code node.title}; bei neuem Set der eingegebene)
	 * @param fulltitle Originaltitel; leer = {@code titel}
	 * @param setcreated bisheriges Aufnahmedatum (Unix-Sekunden, 0 = keins)
	 * @param aufnahmedatum vom Nutzer gesetzt (Formular); hat Vorrang vor {@code setcreated}, nicht vor dem Datum im Titel
	 * @param artistnamen vom Nutzer gesetzte Artists (Name oder Alias)
	 * @param artistnidsBisher bisherige Zuordnung; bleibt, wenn die Erkennung nichts findet (wie Drupal)
	 * @param artistErkennungAus {@code artistdetection_disabled}
	 * @param genresVomArtist {@code taxonomy_by_dj}
	 */
	public record Eingabe(String titel, @Nullable String fulltitle, long setcreated, @Nullable LocalDate aufnahmedatum,
			List<String> artistnamen, List<Integer> artistnidsBisher, boolean artistErkennungAus,
			boolean genresVomArtist) {
	}

	/**
	 * @param genres neue Genres (Vokabular Genres) oder null = unverändert
	 * @param artistErkennungOffen Deezer war nicht erreichbar; später erneut aufbereiten
	 * @param neueArtists dabei angelegte Artists
	 */
	public record Ergebnis(String titel, String fulltitle, String replacetitle, long setcreated, List<Integer> artistnids,
			@Nullable List<Integer> genres, boolean artistErkennungOffen, List<Integer> neueArtists) {
	}

	/** {@code erkenneArtistNamenAusTitle}: bis zu drei Wörter vor einem Bindestrich am Anfang. */
	private static final Pattern ARTIST_MUSTER = Pattern.compile(
			"^([^- ,&0-9\\.]{3,}( [^- ,&0-9\\.]{3,})?( [^- ,&0-9\\.]{3,})?) ?-.*", Pattern.UNIX_LINES);

	private static final Pattern SANTIAGO = Pattern.compile("^[ _-]*santiago[ _-]*", Pattern.UNIX_LINES);

	private final DSLContext dsl;

	private final ArtistAnlage artistAnlage;

	private final ArtistErkennung erkennung;

	private final ArtistQuelle quelle;

	private final SetProperties properties;

	public SetAufbereitung(DSLContext dsl, ArtistAnlage artistAnlage, ArtistErkennung erkennung, ArtistQuelle quelle,
			SetProperties properties) {
		this.dsl = dsl;
		this.artistAnlage = artistAnlage;
		this.erkennung = erkennung;
		this.quelle = quelle;
		this.properties = properties;
	}

	/** Zeitzone des Aufnahmedatums. */
	public java.time.ZoneId zeitzone() {
		return properties.zeitzone();
	}

	/**
	 * @throws UnbekannterArtistException wenn ein angegebener Artist-Name zu keinem oder mehreren Artists passt
	 */
	@Transactional
	public Ergebnis aufbereiten(Eingabe e) {
		Instant jetzt = Instant.now();
		// fill_artist_nids_by_gui
		List<Integer> artistnids = new ArrayList<>(e.artistnidsBisher());
		Map<Integer, String> artists = new LinkedHashMap<>();
		if (!e.artistnamen().isEmpty()) {
			artistnids.clear();
			for (String name : e.artistnamen()) {
				List<Integer> treffer = artistAnlage.artistsMitName(name.strip());
				if (treffer.size() != 1) {
					throw new UnbekannterArtistException(name, treffer.isEmpty() ? "Artist noch nicht angelegt"
							: "Mehrere Artists mit diesem Namen");
				}
				artistnids.add(treffer.getFirst());
			}
			artists.putAll(titel(artistnids));
		}
		// fill_created_by_gui
		long setcreated = e.aufnahmedatum() != null
				? e.aufnahmedatum().atStartOfDay(properties.zeitzone()).toEpochSecond()
				: e.setcreated();
		if (setcreated < 10000) {
			setcreated = 0;
		}
		// setzeFullTitle, erkenneDatumAusFulltitle
		String fulltitle = e.fulltitle() == null || e.fulltitle().isEmpty() ? e.titel() : e.fulltitle();
		String titel = e.titel();
		Optional<Datumserkennung.Treffer> datum = Datumserkennung.erkenne(fulltitle, jetzt, properties.zeitzone());
		if (datum.isPresent()) {
			titel = datum.get().titel();
			setcreated = datum.get().zeitpunkt();
		}
		// bereinigeTitle
		titel = bereinigen(titel);
		String replacetitle = titel;
		boolean offen = false;
		List<Integer> neueArtists = new ArrayList<>();
		if (!e.artistErkennungAus()) {
			// ordneBestehendenArtistZu: verwirft die Artists aus dem Formular, behält aber deren nids, falls nichts passt
			artists.clear();
			// Abweichung von Drupal: blacklisted Artists bleiben auch ohne neuen Treffer nicht stehen
			artistnids.removeAll(blacklisted(artistnids));
			Optional<Zuordnung> zuordnung = zuordnen(titel);
			if (zuordnung.isEmpty()) {
				for (String name : artistNamenAusTitel(titel)) {
					if (!artistAnlage.artistsMitName(name).isEmpty()) {
						continue;
					}
					ArtistErkennung.Pruefung pruefung = erkennung.pruefe(name);
					switch (pruefung.ergebnis()) {
						// angelegt wird der bereinigte Name (ohne „live“ usw.); gibt es ihn schon, lehnt anlegen ab
						case GEFUNDEN -> artistAnlage.anlegen(pruefung.name(), 0, (int) jetzt.getEpochSecond()).ifPresent(nid -> {
							neueArtists.add(nid);
							quelle.deezerMerken(nid, pruefung.deezer().id());
						});
						case NICHT_ERREICHBAR -> offen = true;
						case NICHT_GEFUNDEN -> {
						}
					}
				}
				if (!neueArtists.isEmpty()) {
					zuordnung = zuordnen(titel);
				}
			}
			if (zuordnung.isPresent()) {
				// mehrere-djs/01: Haupt-DJ vorn, erwähnte DJs (Tracklisten) nur mit Signal
				DjReihenfolge.Ergebnis geordnet = DjReihenfolge.ordnen(zuordnung.get().replacetitle(), zuordnung.get().nids(),
						titel(zuordnung.get().nids()));
				replacetitle = geordnet.replacetitle();
				artistnids = geordnet.nids();
				artists.putAll(titel(artistnids));
			}
		}
		replacetitle = doppelteArtistsEntfernen(replacetitle, artists.keySet());
		// generiereTitleAusReplaceTitle
		String neuerTitel = replacetitle;
		for (Map.Entry<Integer, String> artist : artists.entrySet()) {
			neuerTitel = neuerTitel.replace(platzhalter(artist.getKey()), artist.getValue());
		}
		List<Integer> genres = e.genresVomArtist() ? genresDerArtists(artists.keySet()) : null;
		return new Ergebnis(neuerTitel, fulltitle, replacetitle, setcreated, List.copyOf(artistnids), genres, offen,
				List.copyOf(neueArtists));
	}

	/** {@code bereinigeTitle}: Release-Gruppen und Sonderzeichen (SQL), „santiago“, Wortgruppen-Duplikate, Ränder. */
	String bereinigen(String titel) {
		String t = dsl.resultQuery("SELECT public.strip_releasegroups(?)", titel).fetchOne(0, String.class);
		t = dsl.resultQuery("SELECT public.strip_specialchars(?)", t).fetchOne(0, String.class);
		t = t == null ? "" : t;
		t = PhpText.ausBytes(SANTIAGO.matcher(PhpText.alsBytes(t)).replaceAll(""));
		t = wortDuplikateEntfernen(t);
		return PhpText.trim(t, "\t .-_/\\");
	}

	/** {@code removeWordDuplications}: wiederholte Wortgruppen (längste zuerst) nur einmal behalten. */
	static String wortDuplikateEntfernen(String str) {
		List<String> woerter = explode(" ", str);
		int maxLaenge = woerter.size() / 2;
		for (int laenge = maxLaenge; laenge >= 2; laenge--) {
			// wie PHP: die Schleifenvariable wird auf die aktuelle Wortzahl gekürzt (kann so auch 1 werden)
			laenge = Math.min(woerter.size() / 2, laenge);
			java.util.Set<String> gesehen = new java.util.HashSet<>();
			int maxStart = woerter.size() - laenge;
			for (int start = 0; start <= maxStart; start++) {
				String wort = String.join(" ", woerter.subList(Math.min(start, woerter.size()),
						Math.min(start + laenge, woerter.size())));
				if (gesehen.contains(wort)) {
					Optional<String> ohne = folgendeEntfernen(str, wort);
					if (ohne.isEmpty()) {
						continue;
					}
					str = PhpText.trim(ohne.get()).replaceAll(" {2,}", " ");
					woerter = explode(" ", str);
					maxStart = woerter.size() - laenge;
				}
				else {
					gesehen.add(wort);
				}
			}
		}
		return str;
	}

	/** {@code replaceFollowingSubstrings}: alle Vorkommen außer dem ersten entfernen; leer, wenn weniger als zwei. */
	private static Optional<String> folgendeEntfernen(String str, String teil) {
		if (teil.isEmpty()) {
			return Optional.empty(); // PHP: explode('') bricht ab (ValueError)
		}
		List<String> teile = explode(teil, str);
		if (teile.size() < 3) {
			return Optional.empty();
		}
		StringBuilder s = new StringBuilder(teile.getFirst()).append(teil);
		teile.subList(1, teile.size()).forEach(s::append);
		return Optional.of(s.toString());
	}

	private static List<String> explode(String trenner, String text) {
		return List.of(text.split(Pattern.quote(trenner), -1));
	}

	/** {@code entferneDoppelteDJsImReplaceTitle}: jeden Artist-Platzhalter nur einmal. */
	private static String doppelteArtistsEntfernen(String replacetitle, Iterable<Integer> artists) {
		for (int nid : artists) {
			String p = platzhalter(nid);
			int erstes = replacetitle.indexOf(p);
			if (erstes < 0 || replacetitle.indexOf(p, erstes + p.length()) < 0) {
				continue;
			}
			String vorne = replacetitle.substring(0, erstes + p.length());
			String hinten = replacetitle.substring(erstes + p.length()).replace(p, "").replaceAll("[\t ]{2}", " ");
			replacetitle = vorne + hinten;
		}
		return replacetitle;
	}

	static List<String> artistNamenAusTitel(String titel) {
		Matcher m = ARTIST_MUSTER.matcher(PhpText.alsBytes(titel));
		return m.find() ? List.of(PhpText.ausBytes(m.group(1))) : List.of();
	}

	private record Zuordnung(String replacetitle, List<Integer> nids) {
	}

	/** {@code mxl_finde_artist_nids_fuer_title} (SQL). */
	private Optional<Zuordnung> zuordnen(String titel) {
		org.jooq.Record r = dsl.resultQuery("SELECT nids, title FROM public.mxl_finde_artist_nids_fuer_title(?)", titel)
				.fetchOne();
		Integer[] gefunden = r == null ? null : r.get(0, Integer[].class);
		if (gefunden == null) {
			return Optional.empty();
		}
		List<Integer> nids = new ArrayList<>();
		for (Integer nid : gefunden) {
			if (nid != null) {
				nids.add(nid);
			}
		}
		return nids.isEmpty() ? Optional.empty() : Optional.of(new Zuordnung(r.get(1, String.class), nids));
	}

	private List<Integer> blacklisted(List<Integer> nids) {
		if (nids.isEmpty()) {
			return List.of();
		}
		return dsl.resultQuery("SELECT nid FROM mischungxl_artist_nodes WHERE nid = ANY(?) AND artisttype = 'blacklisted'",
				(Object) nids.toArray(Integer[]::new)).fetch(0, Integer.class);
	}

	private Map<Integer, String> titel(List<Integer> nids) {
		Map<Integer, String> titel = new LinkedHashMap<>();
		if (nids.isEmpty()) {
			return titel;
		}
		Map<Integer, String> ausDb = dsl.resultQuery("SELECT nid, title FROM node WHERE nid = ANY(?)",
				(Object) nids.toArray(Integer[]::new)).fetchMap(r -> r.get(0, Integer.class), r -> r.get(1, String.class));
		for (int nid : nids) {
			if (ausDb.containsKey(nid)) {
				titel.put(nid, ausDb.get(nid));
			}
		}
		return titel;
	}

	/** Alle Terms der Artist-Nodes ({@code setzeGenresVomDjFallsGewollt}). */
	private List<Integer> genresDerArtists(java.util.Set<Integer> artists) {
		if (artists.isEmpty()) {
			return List.of();
		}
		return List.copyOf(new LinkedHashSet<>(dsl.resultQuery("""
				SELECT tn.tid FROM term_node tn JOIN node n ON n.vid = tn.vid
				 WHERE n.nid = ANY(?) ORDER BY array_position(?, n.nid), tn.tid""",
				(Object) artists.toArray(Integer[]::new), (Object) artists.toArray(Integer[]::new)).fetch(0, Integer.class)));
	}

	private static String platzhalter(int nid) {
		return "${" + nid + "}";
	}
}
