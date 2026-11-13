package de.zero.ebox.score;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jooq.DSLContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import de.zero.ebox.set.DrupalVariablen;

/**
 * Stündlicher Neuaufbau von {@code mischungxl_scores} (Block C), wie Drupals {@code ScoreData::process}:
 * für jeden Nutzer mit der Drupal-Rolle {@code mischungxl} fünf Teilwerte je aktivem Set.
 *
 * <ol>
 * <li>Rohwerte je Rechner ({@link ScoreRohwerte})</li>
 * <li>Normalisierung auf 0..10000, Rand 5 % (Alter: 0 %); scheitert sie, ist der Teilwert überall 0</li>
 * <li>Ablage mit Faktor 10/50: Drupal gewichtet hier mit dem Gewichtsvektor des <em>anonymen</em> Cron-Nutzers,
 * also immer mit dem Default (10 von 50). So bleibt die Ablage gleich; die echten Nutzergewichte wirken
 * erst beim Lesen ({@link ScoreGewichte}).</li>
 * <li>Zeilen des Nutzers ersetzen, {@code timestamp} = Beginn der Berechnung</li>
 * </ol>
 */
@Service
public class ScoreNeuaufbau {

	/** Anzahl der Teilwerte ({@code score smallint[5]}). */
	public static final int TEILWERTE = 5;

	/** Rand der Normalisierung in Prozent ({@code ScoreCalculatorNormalizer}, Alter: 0). */
	private static final int RAND_PROZENT = 5;

	private static final Logger LOG = LoggerFactory.getLogger(ScoreNeuaufbau.class);

	private final DSLContext dsl;

	private final ScoreRohwerte rohwerte;

	private final DrupalVariablen variablen;

	private final TransactionTemplate transaktion;

	public ScoreNeuaufbau(DSLContext dsl, ScoreRohwerte rohwerte, DrupalVariablen variablen, TransactionTemplate transaktion) {
		this.dsl = dsl;
		this.rohwerte = rohwerte;
		this.variablen = variablen;
		this.transaktion = transaktion;
	}

	/** Alle Nutzer mit Rolle {@code mischungxl} neu berechnen; Fehler bei einem Nutzer brechen den Lauf nicht ab. */
	public Ergebnis alleNeu() {
		long start = System.nanoTime();
		List<Integer> uids = dsl.resultQuery("""
				SELECT u.uid FROM users u
				  JOIN users_roles ur ON ur.uid = u.uid
				  JOIN role r ON r.rid = ur.rid AND r.name = 'mischungxl'
				""").fetch(0, Integer.class);
		int fehler = 0;
		for (int uid : uids) {
			try {
				nutzerNeu(uid);
			}
			catch (RuntimeException e) {
				fehler++;
				LOG.error("Score-Neuaufbau für uid {} fehlgeschlagen", uid, e);
			}
		}
		Ergebnis ergebnis = new Ergebnis(uids.size(), fehler, (System.nanoTime() - start) / 1_000_000);
		LOG.info("Score-Neuaufbau: {} Nutzer in {} ms, {} Fehler", ergebnis.nutzer(), ergebnis.millis(), ergebnis.fehler());
		return ergebnis;
	}

	/** Scores eines Nutzers berechnen und seine Zeilen ersetzen. */
	public void nutzerNeu(int uid) {
		long zeitstempel = System.currentTimeMillis() / 1000;
		int[][] teilwerte = new int[TEILWERTE][];
		List<Integer> aktive = dsl.resultQuery("SELECT n.nid FROM node n JOIN mischungxl_nodes mn ON mn.nid = n.nid WHERE n.status = 1")
				.fetch(0, Integer.class);
		int vokabular = variablen.ganzzahl(DrupalVariablen.VOKABULAR_GENRES);
		List<Optional<Map<Integer, Integer>>> normalisiert = List.of(
				ScoreNormalisierung.normalisiere(rohwerte.genre(uid, vokabular, false), RAND_PROZENT),
				ScoreNormalisierung.normalisiere(rohwerte.genre(uid, vokabular, true), RAND_PROZENT),
				ScoreNormalisierung.normalisiere(rohwerte.artist(uid, false), RAND_PROZENT),
				ScoreNormalisierung.normalisiere(rohwerte.alter(), 0),
				ScoreNormalisierung.normalisiere(rohwerte.artist(uid, true), RAND_PROZENT));
		for (int i = 0; i < TEILWERTE; i++) {
			Map<Integer, Integer> werte = normalisiert.get(i).orElse(Map.of());
			teilwerte[i] = new int[aktive.size()];
			for (int j = 0; j < aktive.size(); j++) {
				teilwerte[i][j] = abgelegt(werte.getOrDefault(aktive.get(j), 0));
			}
		}
		schreibe(uid, zeitstempel, aktive, teilwerte);
	}

	/** {@code round($wert * 10 / 50)}: Drupals Gewichtung mit dem Default-Vektor. */
	static int abgelegt(int normalisiert) {
		double gewichtet = normalisiert * ScoreGewichte.STANDARD / (double) (ScoreGewichte.STANDARD * TEILWERTE);
		return (int) ScoreNormalisierung.phpRunden(gewichtet);
	}

	private void schreibe(int uid, long zeitstempel, List<Integer> nids, int[][] teilwerte) {
		List<Object> binds = new ArrayList<>(List.of(uid, zeitstempel, nids.toArray(Integer[]::new)));
		for (int[] spalte : teilwerte) {
			binds.add(Arrays.stream(spalte).boxed().toArray(Integer[]::new));
		}
		transaktion.executeWithoutResult(status -> {
			dsl.execute("DELETE FROM mischungxl_scores WHERE uid = ?", uid);
			dsl.execute("""
					INSERT INTO mischungxl_scores (nid, uid, timestamp, score)
					SELECT t.nid, ?, ?, ARRAY[t.a, t.b, t.c, t.d, t.e]::smallint[]
					  FROM unnest(?::integer[], ?::integer[], ?::integer[], ?::integer[], ?::integer[], ?::integer[]) AS t(nid, a, b, c, d, e)
					""", binds.toArray());
		});
	}

	/** Ergebnis eines Laufs über alle Nutzer. */
	public record Ergebnis(int nutzer, int fehler, long millis) {
	}
}
