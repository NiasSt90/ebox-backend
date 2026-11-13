package de.zero.ebox.score;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.transaction.annotation.Transactional;

import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;

/**
 * Gesamtlauf auf dem Seed gegen das Ergebnis von Drupals Score-Cron auf demselben Datenstand
 * ({@code score/drupal-seed-scores.txt}). Der Alters-Teilwert hängt von {@code now()} ab und darf
 * abweichen; seine Reihenfolge prüft ein eigener Test.
 */
@SpringBootTest
@Import(SeededLegacyDatabaseTestConfiguration.class)
@Transactional // zurückrollen: andere Tests erwarten die Seed-Scores
class ScoreNeuaufbauIntegrationTest {

	@Autowired
	ScoreNeuaufbau neuaufbau;

	@Autowired
	DSLContext dsl;

	@Test
	void gleicheTeilwerteWieDrupal() throws IOException {
		long vorher = System.currentTimeMillis() / 1000;
		ScoreNeuaufbau.Ergebnis ergebnis = neuaufbau.alleNeu();
		assertThat(ergebnis.nutzer()).as("alle Nutzer mit Rolle mischungxl").isEqualTo(5);
		assertThat(ergebnis.fehler()).isZero();

		Map<String, Integer[]> erwartet = drupal();
		Map<String, Integer[]> ist = new HashMap<>();
		dsl.resultQuery("SELECT uid, nid, score, timestamp FROM mischungxl_scores").forEach(r -> {
			ist.put(r.get(0, Integer.class) + "|" + r.get(1, Integer.class), r.get(2, Integer[].class));
			assertThat(r.get(3, Long.class)).isGreaterThanOrEqualTo(vorher);
		});
		assertThat(ist.keySet()).as("alle aktiven Sets je Nutzer").containsExactlyInAnyOrderElementsOf(erwartet.keySet());
		erwartet.forEach((schluessel, werte) -> {
			Integer[] berechnet = ist.get(schluessel);
			for (int i = 0; i < ScoreNeuaufbau.TEILWERTE; i++) {
				if (i == 3) {
					// Alter hängt von now() ab und wird vor dem Normalisieren gerundet; auf dem Seed liegen alle Sets
					// in wenigen Wochen, eine Rundungsstufe sind dann rund 14 Punkte und verschiebt sich binnen
					// Stunden. Deshalb hier nur der Bereich (Reihenfolge: eigener Test). Auf dem Prod-Dump (beide
					// Läufe in derselben Minute) wich der Wert höchstens um 1 ab.
					assertThat(berechnet[i]).as(schluessel + " Alter").isBetween(0, 2000);
				}
				else {
					assertThat(berechnet[i]).as(schluessel + " Teilwert " + i).isEqualTo(werte[i]);
				}
			}
		});
	}

	@Test
	void alterSteigtMitDemErstellungsdatum() {
		neuaufbau.nutzerNeu(2);
		List<Integer> alter = dsl.resultQuery(
				"SELECT s.score[4] FROM mischungxl_scores s JOIN node n USING (nid) WHERE s.uid = 2 ORDER BY n.created, n.nid")
				.fetch(0, Integer.class);
		assertThat(alter).isSorted().startsWith(0).endsWith(2000);
	}

	private static Map<String, Integer[]> drupal() throws IOException {
		List<String> zeilen = new ClassPathResource("score/drupal-seed-scores.txt").getContentAsString(StandardCharsets.UTF_8)
				.lines().filter(z -> !z.isBlank() && !z.startsWith("#")).toList();
		Map<String, Integer[]> werte = new HashMap<>();
		for (String zeile : zeilen) {
			String[] teile = zeile.split("\\|");
			Integer[] score = Arrays.stream(teile[2].replaceAll("[{}]", "").split(",")).map(Integer::valueOf)
					.toArray(Integer[]::new);
			werte.put(teile[0] + "|" + teile[1], score);
		}
		return werte;
	}
}
