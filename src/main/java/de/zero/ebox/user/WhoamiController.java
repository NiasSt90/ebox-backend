package de.zero.ebox.user;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Interner Diagnose-Endpunkt (nicht Teil der Legacy-API): zeigt, als wen ebox-backend den Aufrufer
 * erkennt. Dient nur dem Nachweis von Auth-Etappe 1.
 *
 * <p><b>Vorläufig:</b> nginx leitet {@code /ebox/internal/*} nicht weiter, von außen ist er also nicht
 * erreichbar. Er wird entfernt oder abgesichert, sobald echte Endpunkte den Nachweis übernehmen bzw.
 * spätestens mit Spring Security (Etappe 3).
 */
@RestController
class WhoamiController {

	@GetMapping("/ebox/internal/whoami")
	AktuellerNutzer whoami(AktuellerNutzer nutzer) {
		return nutzer;
	}

	/** Wie Drupal: ungültiger Token → 403 (Antwortform der Legacy-API folgt in späteren Tickets). */
	@ExceptionHandler(UngueltigerTokenException.class)
	ResponseEntity<Map<String, String>> ungueltigerToken(UngueltigerTokenException e) {
		return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("fehler", e.getMessage()));
	}
}
