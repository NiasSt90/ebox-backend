package de.zero.ebox.score;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

class ScoreNormalisierungTest {

	@Test
	void bildetLinearAbMitRand() {
		Map<Integer, Double> roh = Map.of(1, 0.0, 2, 50.0, 3, 100.0, 4, 2.0, 5, 99.0);
		assertThat(ScoreNormalisierung.normalisiere(roh, 5)).hasValueSatisfying(n -> {
			assertThat(n).containsEntry(1, 0).containsEntry(3, 10000).containsEntry(4, 0).containsEntry(5, 10000);
			// 10000 / 90 * (50 - 5)
			assertThat(n).containsEntry(2, 5000);
		});
		assertThat(ScoreNormalisierung.normalisiere(Map.of(1, 0.0, 2, 25.0, 3, 100.0), 0))
				.hasValueSatisfying(n -> assertThat(n).containsEntry(2, 2500));
	}

	@Test
	void ohneSpannweiteOderOhneWertZwischenDenRaendernLeer() {
		assertThat(ScoreNormalisierung.normalisiere(Map.of(), 5)).isEmpty();
		assertThat(ScoreNormalisierung.normalisiere(Map.of(1, 3.0, 2, 3.0), 5)).isEmpty();
		assertThat(ScoreNormalisierung.normalisiere(Map.of(1, 0.0, 2, 10.0), 5)).as("nur Ränder").isEmpty();
	}

	@Test
	void negativeRohwerte() {
		assertThat(ScoreNormalisierung.normalisiere(Map.of(1, -10000.0, 2, -5000.0, 3, 0.0), 5))
				.hasValueSatisfying(n -> assertThat(n).containsEntry(1, 0).containsEntry(2, 5000).containsEntry(3, 10000));
	}

	@Test
	void phpRundenHaelftenVonDerNullWeg() {
		assertThat(ScoreNormalisierung.phpRunden(2.5)).isEqualTo(3);
		assertThat(ScoreNormalisierung.phpRunden(-2.5)).isEqualTo(-3);
		assertThat(ScoreNormalisierung.phpRunden(0.49999999999999994)).isEqualTo(0);
		assertThat(ScoreNormalisierung.phpRunden(1499.5)).isEqualTo(1500);
	}

	@Test
	void ablageMitDefaultGewicht() {
		assertThat(ScoreNeuaufbau.abgelegt(10000)).isEqualTo(2000);
		assertThat(ScoreNeuaufbau.abgelegt(6852)).as("1370,4").isEqualTo(1370);
		assertThat(ScoreNeuaufbau.abgelegt(2)).as("0,4").isEqualTo(0);
		assertThat(ScoreNeuaufbau.abgelegt(3)).as("0,6").isEqualTo(1);
		assertThat(ScoreNeuaufbau.abgelegt(25)).isEqualTo(5);
	}
}
