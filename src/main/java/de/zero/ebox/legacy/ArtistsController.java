package de.zero.ebox.legacy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import de.zero.ebox.artist.ArtistSuche;
import de.zero.ebox.user.AktuellerNutzer;
import de.zero.ebox.user.DrupalRechte;

/**
 * Neuer Dienst für den Filter-Editor: {@code GET js-api/mischungxl/artists?s=<teil>} sucht aktive Artists
 * (höchstens 20, Namensanfang zuerst), {@code ?djid[]=…} liefert die Artists zu djids. Antwort
 * {@code [{djid, nid, name}]}; {@code djid} ist der Wert für {@code djs[]} in Filtern. Recht {@code access mischungxl}.
 */
@RestController
class ArtistsController {

	static final int MAX_TREFFER = 20;

	private final ArtistSuche suche;

	private final DrupalRechte rechte;

	ArtistsController(ArtistSuche suche, DrupalRechte rechte) {
		this.suche = suche;
		this.rechte = rechte;
	}

	@GetMapping(path = { "/js-api/mischungxl/artists", "/js-api/mischungxl/artists.json" }, produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<List<Map<String, Object>>> artists(LegacyParameter parameter, AktuellerNutzer nutzer) {
		if (!rechte.hat(nutzer.uid(), DownloadController.RECHT)) {
			return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
		}
		List<ArtistSuche.Treffer> treffer;
		if (parameter.vorhanden("djid")) {
			treffer = suche.nachDjids(parameter.textListe("djid").stream().filter(t -> t.matches("[1-9]\\d{0,8}"))
					.map(Integer::valueOf).toList());
		}
		else {
			String teil = parameter.roh("s");
			treffer = teil == null || teil.isBlank() ? List.of() : suche.nachName(teil.strip(), MAX_TREFFER);
		}
		return ResponseEntity.ok(treffer.stream().map(t -> {
			Map<String, Object> eintrag = new LinkedHashMap<>();
			eintrag.put("djid", t.djid());
			eintrag.put("nid", t.nid());
			eintrag.put("name", t.name());
			return eintrag;
		}).toList());
	}
}
