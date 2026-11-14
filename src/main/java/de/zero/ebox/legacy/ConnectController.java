package de.zero.ebox.legacy;

import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import de.zero.ebox.user.AktuellerNutzer;
import de.zero.ebox.user.AktuellerNutzerErmittlung;
import de.zero.ebox.user.Anmeldeweg;

/**
 * {@code POST js-api/mischungxl/connect} (Vertrag 4.2): der erkannte Nutzer samt Legacy-Token. Behoben: ohne
 * Passwort-Hash, Mail und {@code init}. Das Web-Frontend holt sich hier nach dem OIDC-Login per Bearer-Token den
 * Legacy-Token für die Pfade, die noch Drupal bedient.
 */
@RestController
class ConnectController {

	private final DrupalNutzerobjekt nutzerobjekt;

	private final AktuellerNutzerErmittlung ermittlung;

	ConnectController(DrupalNutzerobjekt nutzerobjekt, AktuellerNutzerErmittlung ermittlung) {
		this.nutzerobjekt = nutzerobjekt;
		this.ermittlung = ermittlung;
	}

	@PostMapping(path = { "/js-api/mischungxl/connect", "/js-api/mischungxl/connect.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	Map<String, Object> connect(AktuellerNutzer nutzer, HttpServletRequest request) {
		Map<String, Object> antwort = new LinkedHashMap<>();
		// session_id(): bei Token/JWT/anonym gab es nur eine Wegwerf-Session, die kein Client nutzt
		String sid = nutzer.anmeldeweg() == Anmeldeweg.SESSION ? ermittlung.sessionIdAusCookie(request) : null;
		antwort.put("sessid", sid == null ? "" : sid);
		antwort.put("user", nutzerobjekt.laden(nutzer.uid()));
		return antwort;
	}
}
