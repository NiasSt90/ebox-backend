package de.zero.ebox.werkzeug;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import de.zero.ebox.set.SetAufbereitung;
import de.zero.ebox.set.SetAufbereitung.Eingabe;
import de.zero.ebox.set.SetAufbereitung.Ergebnis;
import de.zero.ebox.set.SetProperties;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Werkzeug für den Abgleich der Set-Aufbereitung (E6/04), kein Test: rechnet die Aufbereitung für die Eingabezeilen
 * (JSON, wie {@code difftest/aufbereitung/abgleich.sh} sie exportiert) gegen eine bestehende Datenbank, jede Zeile in
 * einer zurückgerollten Transaktion, und schreibt eine JSON-Zeile je Set. Ohne Anfragen an Deezer (wie Drupal mit gesperrtem Last.fm).
 * <p>
 * Aufruf (macht {@code abgleich.sh}): {@code ./mvnw test -Dtest=AufbereitungAbgleich -Dabgleich.ein=… -Dabgleich.aus=…
 * -Dspring.datasource.url=…}
 */
@EnabledIfSystemProperty(named = "abgleich.ein", matches = ".+")
@SpringBootTest(properties = { "spring.flyway.enabled=false", "ebox.artistquellen.aktiv=false", "ebox.jobs.score.enabled=false" })
class AufbereitungAbgleich {

	@Autowired
	SetAufbereitung aufbereitung;

	@Autowired
	SetProperties properties;

	@Autowired
	TransactionTemplate transaktion;

	@Test
	void abgleichen() throws Exception {
		JsonMapper mapper = JsonMapper.builder().build();
		List<String> zeilen = Files.readAllLines(Path.of(System.getProperty("abgleich.ein")), StandardCharsets.UTF_8);
		try (BufferedWriter aus = Files.newBufferedWriter(Path.of(System.getProperty("abgleich.aus")), StandardCharsets.UTF_8)) {
			for (String zeile : zeilen) {
				JsonNode e = mapper.readTree(zeile);
				Map<String, Object> ergebnis = new LinkedHashMap<>();
				ergebnis.put("nid", e.path("nid").asInt());
				try {
					Ergebnis r = transaktion.execute(status -> {
						status.setRollbackOnly();
						return aufbereitung.aufbereiten(eingabe(e));
					});
					ergebnis.put("title", r.titel());
					ergebnis.put("replacetitle", r.replacetitle());
					ergebnis.put("fulltitle", r.fulltitle());
					ergebnis.put("setcreated", r.setcreated());
					ergebnis.put("artistnids", "{" + String.join(",", r.artistnids().stream().map(String::valueOf).toList()) + "}");
					ergebnis.put("genres", r.genres());
				}
				catch (RuntimeException ex) {
					ergebnis.put("fehler", ex.getClass().getSimpleName() + ": " + ex.getMessage());
				}
				aus.write(mapper.writeValueAsString(ergebnis));
				aus.newLine();
			}
		}
	}

	/** Wie Block A ein gespeichertes Set: Datum aus {@code setcreated}, Artists aus {@code artistnids}. */
	private Eingabe eingabe(JsonNode e) {
		long setcreated = e.path("setcreated").asLong();
		LocalDate datum = setcreated >= 10000
				? LocalDate.ofInstant(Instant.ofEpochSecond(setcreated), properties.zeitzone())
				: null;
		List<Integer> artistnids = new ArrayList<>();
		String nids = e.path("artistnids").asString("");
		for (String nid : nids.replaceAll("[{}]", "").split(",")) {
			if (!nid.isBlank() && !nid.equals("NULL")) {
				artistnids.add(Integer.parseInt(nid.trim()));
			}
		}
		return new Eingabe(e.path("title").asString(""), e.path("fulltitle").asString(null), 0, datum, List.of(),
				artistnids, "1".equals(e.path("artistdetection_disabled").asString("0")),
				e.path("taxonomy_by_dj").asInt() == 1);
	}
}
