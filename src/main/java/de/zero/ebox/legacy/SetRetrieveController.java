package de.zero.ebox.legacy;

import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import de.zero.ebox.set.SetLesedaten;
import de.zero.ebox.user.AktuellerNutzer;

/**
 * {@code GET js-api/mischungxl/{nid}} (retrieve, Vertrag 4.4): ein {@code Mxlnode}. Keine Statusprüfung –
 * auch deaktivierte Sets kommen, auch anonym; eine unbekannte nid ergibt 200 mit leerem Objekt.
 */
@RestController
class SetRetrieveController {

	private final MxlnodeAbbildung abbildung;

	SetRetrieveController(MxlnodeAbbildung abbildung) {
		this.abbildung = abbildung;
	}

	@GetMapping(path = { "/js-api/mischungxl/{nid:\\d+}", "/js-api/mischungxl/{nid:\\d+}.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	Map<String, @Nullable Object> retrieve(@PathVariable String nid, AktuellerNutzer nutzer) {
		int id;
		try {
			id = Integer.parseInt(nid);
		}
		catch (NumberFormatException e) {
			return abbildung.leer();
		}
		SetLesedaten node = abbildung.lade(List.of(id), nutzer).get(id);
		return node == null ? abbildung.leer() : abbildung.abbilden(node);
	}
}
