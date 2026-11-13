package de.zero.ebox.legacy;

import java.util.List;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import de.zero.ebox.artist.ArtistLeser;
import de.zero.ebox.set.SetAenderungen;
import de.zero.ebox.user.AktuellerNutzer;

/** Delta-Abgleich der Android-App: was hat sich seit {@code since} geändert (Vertrag 4.7, 4.9). */
@RestController
class ModifiedController {

	/** Plays zählen erst nach der Mindestpause ({@code MINIMUM_MINUTES_BETWEEN_PLAYS}). */
	private static final long MINDESTPAUSE_SEKUNDEN = 20 * 60;

	private final SetAenderungen sets;

	private final ArtistLeser artists;

	ModifiedController(SetAenderungen sets, ArtistLeser artists) {
		this.sets = sets;
		this.artists = artists;
	}

	/**
	 * {@code POST js-api/mischungxl/modifiedsets?since=}: nids geänderter Sets. Bei {@code since == 0}
	 * nur aktive, sonst auch deaktivierte (Nachbau-Pflicht).
	 */
	@PostMapping(path = { "/js-api/mischungxl/modifiedsets", "/js-api/mischungxl/modifiedsets.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	List<Integer> modifiedsets(LegacyParameter parameter, AktuellerNutzer nutzer) {
		String since = parameter.pflicht("since");
		long jetzt = System.currentTimeMillis() / 1000;
		return sets.geaendertSeit(Php.alsInt(since), nutzer.uid(), jetzt - MINDESTPAUSE_SEKUNDEN, Php.gleichNull(since));
	}

	/** {@code POST js-api/mischungxl/modifiedartists?since=}: djids mit neueren Last.fm-Daten. */
	@PostMapping(path = { "/js-api/mischungxl/modifiedartists", "/js-api/mischungxl/modifiedartists.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	List<Integer> modifiedartists(LegacyParameter parameter) {
		return artists.lastfmAktualisiertSeit(Php.alsInt(parameter.pflicht("since")));
	}
}
