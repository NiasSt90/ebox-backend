package de.zero.ebox.score;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Rechenschritte des Score-Neuaufbaus mit Drupals Gleitkomma-Semantik
 * ({@code ScoreCalculatorNormalizer}, PHP 8.4 {@code round()}).
 */
final class ScoreNormalisierung {

	/** Obergrenze eines normalisierten Teilwerts. */
	static final int MAXIMUM = 10000;

	private ScoreNormalisierung() {
	}

	/**
	 * Bildet Rohwerte linear auf {@code 0..10000} ab; die untersten und obersten {@code randProzent} der
	 * Spannweite werden zu 0 bzw. 10000.
	 *
	 * @return leer, wo Drupal eine Exception wirft (keine Spannweite oder kein Wert zwischen den Rändern);
	 *         der Teilwert ist dann für alle Sets 0
	 */
	static Optional<Map<Integer, Integer>> normalisiere(Map<Integer, Double> roh, int randProzent) {
		if (roh.isEmpty()) {
			return Optional.empty();
		}
		double min = roh.values().stream().mapToDouble(Double::doubleValue).min().orElseThrow();
		double max = roh.values().stream().mapToDouble(Double::doubleValue).max().orElseThrow();
		double untereGrenze = min + (max - min) / 100 * randProzent;
		double obereGrenze = max - (max - min) / 100 * randProzent;
		if (obereGrenze == untereGrenze) {
			return Optional.empty();
		}
		double faktor = MAXIMUM / (obereGrenze - untereGrenze);
		Map<Integer, Integer> ergebnis = new HashMap<>();
		int berechnet = 0;
		for (Map.Entry<Integer, Double> e : roh.entrySet()) {
			double wert = e.getValue();
			if (wert <= untereGrenze) {
				ergebnis.put(e.getKey(), 0);
			}
			else if (wert >= obereGrenze) {
				ergebnis.put(e.getKey(), MAXIMUM);
			}
			else {
				ergebnis.put(e.getKey(), (int) Math.floor(faktor * (wert - untereGrenze)));
				berechnet++;
			}
		}
		return berechnet == 0 ? Optional.empty() : Optional.of(ergebnis);
	}

	/** PHP-8.4-{@code round($wert)}: kaufmännisch, Hälften von der Null weg, exakt auf dem double-Wert. */
	static double phpRunden(double wert) {
		if (Double.isNaN(wert) || Double.isInfinite(wert)) {
			return wert;
		}
		return new BigDecimal(wert).setScale(0, RoundingMode.HALF_UP).doubleValue();
	}
}
