package de.zero.ebox.artist;

import static de.zero.ebox.db.legacy.Tables.MISCHUNGXL_ARTIST_NODES;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.jooq.DSLContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import de.zero.ebox.node.DrupalNodes;
import de.zero.ebox.node.PhpText;
import de.zero.ebox.set.DrupalVariablen;

/**
 * Legt einen Artist an wie Drupals {@code ArtistDao::createArtistNode}: Name prüfen ({@code ArtistValidator}), Node
 * und {@code mischungxl_artist_nodes} schreiben, Sets für die Artist-Erkennung vormerken.
 */
@Service
public class ArtistAnlage {

	/** {@code REGEX_ARTISTNAME_GOOD} mit {@code /i}, auf Bytes wie PHP. */
	private static final Pattern NAME_GUT = Pattern.compile(PhpText.alsBytes("^[a-z0-9 \\.()\\/é\\-äüöë&]*$"),
			Pattern.CASE_INSENSITIVE);

	/** Kurze Namen, die trotzdem erlaubt sind. */
	private static final Set<String> KURZ_ERLAUBT = Set.of("atb", "ram", "edx", "va", "air");

	private static final Logger log = LoggerFactory.getLogger(ArtistAnlage.class);

	private final DSLContext dsl;

	private final DrupalNodes nodes;

	private final DrupalVariablen variablen;

	public ArtistAnlage(DSLContext dsl, DrupalNodes nodes, DrupalVariablen variablen) {
		this.dsl = dsl;
		this.nodes = nodes;
		this.variablen = variablen;
	}

	/**
	 * @return Grund, warum der Name nicht geht; leer = zulässig
	 */
	@Transactional(readOnly = true)
	public Optional<String> namePruefen(String name) {
		String klein = PhpText.klein(name);
		List<String> genres = dsl.resultQuery("SELECT name FROM term_data WHERE vid = ?",
				variablen.ganzzahl(DrupalVariablen.VOKABULAR_GENRES)).fetch(0, String.class);
		if (genres.stream().anyMatch(g -> PhpText.klein(g).equals(klein))) {
			return Optional.of("Es gibt ein Genre mit diesem Namen");
		}
		if (PhpText.strlen(name) < 4 && !KURZ_ERLAUBT.contains(name)) {
			return Optional.of("Name muss mindestens 4 Zeichen lang sein");
		}
		if (!zulaessigeZeichen(name)) {
			return Optional.of("Name enthält unzulässige Zeichen");
		}
		if (!artistsMitName(name).isEmpty()) {
			return Optional.of("Artist mit diesem Namen oder Alias existiert bereits");
		}
		return Optional.empty();
	}

	/** {@code REGEX_ARTISTNAME_GOOD}: sonst löscht die Artist-Bereinigung den Artist wieder. */
	public static boolean zulaessigeZeichen(String name) {
		return NAME_GUT.matcher(PhpText.alsBytes(name)).matches();
	}

	/** nids der Artists mit diesem Namen oder Alias, ohne Groß/Klein ({@code ArtistDao::get_artist_by_name}). */
	@Transactional(readOnly = true)
	public List<Integer> artistsMitName(String name) {
		return dsl.resultQuery("""
				SELECT DISTINCT nid FROM (SELECT unnest(aliases) AS name, nid FROM mischungxl_artist_nodes
				                          UNION SELECT name, nid FROM mischungxl_artist_nodes) namen
				 WHERE lower(name) = lower(?)
				 ORDER BY nid""", name).fetch(0, Integer.class);
	}

	/**
	 * Neuer Artist, Name klein geschrieben; {@code uid} 0 bei der Automatik (wie Drupal), sonst wer ihn anlegt.
	 *
	 * @return nid, leer wenn der Name nicht zulässig ist
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public Optional<Integer> anlegen(String name, int uid, int jetzt) {
		Optional<String> grund = namePruefen(name);
		if (grund.isPresent()) {
			log.info("Artist nicht angelegt: {}", grund.get());
			return Optional.empty();
		}
		String titel = PhpText.klein(name);
		int nid = nodes.anlegen(DrupalNodes.Typ.ARTIST, titel, uid, 1, jetzt);
		dsl.insertInto(MISCHUNGXL_ARTIST_NODES)
				.set(MISCHUNGXL_ARTIST_NODES.NID, nid).set(MISCHUNGXL_ARTIST_NODES.NAME, titel)
				.set(MISCHUNGXL_ARTIST_NODES.ALIASES, new String[0]).set(MISCHUNGXL_ARTIST_NODES.COUNTRY, "")
				.set(MISCHUNGXL_ARTIST_NODES.LASTFM_ARTISTINFO, "").set(MISCHUNGXL_ARTIST_NODES.LASTFM_ARTISTNAME, "")
				.set(MISCHUNGXL_ARTIST_NODES.LASTFM_ARTISTINFO_TIMESTAMP, 0)
				.set(MISCHUNGXL_ARTIST_NODES.ARTISTTYPE, "normal")
				.set(MISCHUNGXL_ARTIST_NODES.LASTFM_ERRORCOUNT, (short) 0).set(MISCHUNGXL_ARTIST_NODES.LASTFM_NEXTTRY, 0)
				.set(MISCHUNGXL_ARTIST_NODES.LASTFM_IMG_LOCAL, false)
				.execute();
		// setNodesDirty: Sets, deren Titel den neuen Artist enthalten könnten, neu aufbereiten
		dsl.query("SELECT public.mxl_setze_nodes_auf_redetect_artist(?)", nid).execute();
		log.info("Artist angelegt: nid {}", nid);
		return Optional.of(nid);
	}
}
