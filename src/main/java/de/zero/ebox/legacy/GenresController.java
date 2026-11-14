package de.zero.ebox.legacy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import de.zero.ebox.genre.Genres;
import de.zero.ebox.user.AktuellerNutzer;
import de.zero.ebox.user.DrupalRechte;

/**
 * Neuer Dienst für den Filter-Editor: {@code GET js-api/mischungxl/genres} →
 * {@code [{tid, vid, vocabulary: "genre"|"tag", name, parent, weight}]}, Genres vor Tags. Recht {@code access mischungxl}.
 */
@RestController
class GenresController {

	private final Genres genres;

	private final DrupalRechte rechte;

	GenresController(Genres genres, DrupalRechte rechte) {
		this.genres = genres;
		this.rechte = rechte;
	}

	@GetMapping(path = { "/js-api/mischungxl/genres", "/js-api/mischungxl/genres.json" }, produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<List<Map<String, Object>>> genres(AktuellerNutzer nutzer) {
		if (!rechte.hat(nutzer.uid(), DownloadController.RECHT)) {
			return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
		}
		return ResponseEntity.ok(genres.alle().stream().map(b -> {
			Map<String, Object> eintrag = new LinkedHashMap<>();
			eintrag.put("tid", b.tid());
			eintrag.put("vid", b.vid());
			eintrag.put("vocabulary", b.vokabular().name().toLowerCase(Locale.ROOT));
			eintrag.put("name", b.name());
			eintrag.put("parent", b.parent());
			eintrag.put("weight", b.weight());
			return eintrag;
		}).toList());
	}
}
