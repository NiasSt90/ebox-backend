package de.zero.ebox.legacy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import de.zero.ebox.play.PlayMeldungen;
import de.zero.ebox.play.PlayMeldungen.LaufenderPlay;
import de.zero.ebox.set.SetLesedaten;
import de.zero.ebox.user.AktuellerNutzer;
import de.zero.ebox.user.DrupalRechte;

/**
 * Neuer Dienst „playing at the moment“ (Inventur der UI-Features; Drupal hatte nur einen HTML-Block):
 * {@code GET js-api/mischungxl/playing} → {@code [{timestamp, uid, name, caller, set: Mxlnode}]} der Plays der
 * letzten 120 min, neueste zuerst. Recht wie der Block: {@code access mischungxl}.
 */
@RestController
class PlayingController {

	/** {@code LISTENING_SHOW_MINUTES}. */
	static final long ZEITRAUM_SEKUNDEN = 120 * 60;

	private final PlayMeldungen plays;

	private final MxlnodeAbbildung abbildung;

	private final DrupalRechte rechte;

	PlayingController(PlayMeldungen plays, MxlnodeAbbildung abbildung, DrupalRechte rechte) {
		this.plays = plays;
		this.abbildung = abbildung;
		this.rechte = rechte;
	}

	@GetMapping(path = { "/js-api/mischungxl/playing", "/js-api/mischungxl/playing.json" }, produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<List<Map<String, @Nullable Object>>> playing(AktuellerNutzer nutzer) {
		if (!rechte.hat(nutzer.uid(), DownloadController.RECHT)) {
			return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
		}
		List<LaufenderPlay> laufend = plays.seit(System.currentTimeMillis() / 1000 - ZEITRAUM_SEKUNDEN);
		Map<Integer, SetLesedaten> sets = abbildung.lade(laufend.stream().map(LaufenderPlay::nid).distinct().toList(), nutzer);
		return ResponseEntity.ok(laufend.stream().filter(p -> sets.containsKey(p.nid())).map(p -> {
			Map<String, @Nullable Object> eintrag = new LinkedHashMap<>();
			eintrag.put("timestamp", p.zeitstempel());
			eintrag.put("uid", p.uid());
			eintrag.put("name", p.name() == null ? "" : p.name());
			eintrag.put("caller", p.client());
			eintrag.put("set", abbildung.abbilden(sets.get(p.nid())));
			return eintrag;
		}).toList());
	}
}
