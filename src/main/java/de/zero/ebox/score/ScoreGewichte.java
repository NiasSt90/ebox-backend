package de.zero.ebox.score;

import java.util.Arrays;

import org.jooq.DSLContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Gewichte des {@code Scores} pro Nutzer ({@code mischungxl_user_settings}, Name {@code scoring_vector},
 * JSON-Array), angewandt <b>beim Lesen</b> (Entscheidung Hintergrundjobs).
 *
 * <p>Gespeichert sind fünf Teilwerte, wie Drupal sie ablegt (normalisiert und mit dem Default-Gewicht
 * 10 von 50 multipliziert, siehe {@link ScoreNeuaufbau}). Gelesen wird {@code Σ teilwert[i] · gewicht[i] / 10}:
 * Bei den Default-Gewichten 10/10/10/10/10 ist das genau die Summe, die Drupal liefert.
 */
@Service
public class ScoreGewichte {

	/** Gewicht eines Teilwerts ohne Einstellung ({@code MxlDao::get_user_scoring_vector}). */
	public static final int STANDARD = 10;

	private static final Logger LOG = LoggerFactory.getLogger(ScoreGewichte.class);

	private final DSLContext dsl;

	private final JsonMapper mapper;

	public ScoreGewichte(DSLContext dsl, JsonMapper mapper) {
		this.dsl = dsl;
		this.mapper = mapper;
	}

	/**
	 * SQL-Ausdruck für den gewichteten Score einer Zeile von {@code mischungxl_scores}; enthält genau einen
	 * Bind-Platzhalter für {@link #gewichte(int)}.
	 *
	 * @param spalte die Score-Spalte, z. B. {@code score.score}
	 */
	public static String summeSql(String spalte) {
		return "(SELECT round(sum(t.s * t.w)::numeric / " + STANDARD + ") FROM unnest(" + spalte
				+ ", ?::integer[]) AS t(s, w) WHERE t.s IS NOT NULL)";
	}

	/** Gewichte des Nutzers für die fünf Teilwerte; fehlende oder ungültige Einträge gelten als {@link #STANDARD}. */
	@Transactional(readOnly = true)
	public Integer[] gewichte(int uid) {
		Integer[] gewichte = new Integer[ScoreNeuaufbau.TEILWERTE];
		Arrays.fill(gewichte, STANDARD);
		String json = dsl.resultQuery("SELECT value FROM mischungxl_user_settings WHERE uid = ? AND name = 'scoring_vector' ORDER BY id DESC LIMIT 1", uid)
				.fetchOne(0, String.class);
		if (json == null || json.isBlank()) {
			return gewichte;
		}
		try {
			JsonNode vektor = mapper.readTree(json);
			for (int i = 0; i < gewichte.length; i++) {
				JsonNode wert = vektor.isArray() ? vektor.get(i) : vektor.get(String.valueOf(i));
				if (wert != null && (wert.isNumber() || wert.isString() && wert.asString().matches("-?\\d+"))) {
					gewichte[i] = wert.asInt();
				}
			}
		}
		catch (JacksonException e) {
			LOG.warn("Ungültiger scoring_vector für uid {}, es gelten die Standardgewichte", uid);
		}
		return gewichte;
	}
}
