package de.zero.ebox.legacy;

import java.util.List;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import de.zero.ebox.artist.ArtistSuche;

/**
 * {@code POST js-api/mischungxl/djs?s=<präfix>[&perpage=&page=]} (Vertrag 4.18): Artist-Namen aktiver
 * Sets mit Präfix, als {@code [{"djname": "…"}]}. Genutzt von Kodi; {@code s} ist Pflicht.
 */
@RestController
class DjsController {

	private static final long STANDARD_PRO_SEITE = 30;

	private final ArtistSuche artistSuche;

	DjsController(ArtistSuche artistSuche) {
		this.artistSuche = artistSuche;
	}

	@PostMapping(path = { "/js-api/mischungxl/djs", "/js-api/mischungxl/djs.json" }, produces = MediaType.APPLICATION_JSON_VALUE)
	List<Map<String, String>> djs(LegacyParameter parameter) {
		String praefix = parameter.pflicht("s");
		DrupalPager pager = DrupalPager.berechne(parameter.roh("perpage"), STANDARD_PRO_SEITE, parameter.roh("page"),
				() -> artistSuche.zaehleDjNamen(praefix));
		if (pager.liefertNichts()) {
			return List.of();
		}
		return artistSuche.djNamen(praefix, pager.offset(), pager.limit()).stream()
				.map(name -> Map.of("djname", name))
				.toList();
	}
}
