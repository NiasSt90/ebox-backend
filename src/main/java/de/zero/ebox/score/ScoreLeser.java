package de.zero.ebox.score;

import java.math.BigDecimal;
import java.util.List;

import org.jooq.DSLContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Liest gewichtete Scores eines Nutzers. */
@Service
public class ScoreLeser {

	private final DSLContext dsl;

	private final ScoreGewichte gewichte;

	public ScoreLeser(DSLContext dsl, ScoreGewichte gewichte) {
		this.dsl = dsl;
		this.gewichte = gewichte;
	}

	/**
	 * Scores, die seit {@code seit} neu berechnet wurden ({@code timestamp >= seit}), wie Drupals
	 * {@code modifiedscores}; Reihenfolge undefiniert.
	 *
	 * @param nurAktive nur aktive Sets (Drupal: bei {@code since == 0}); sonst auch deaktivierte
	 */
	@Transactional(readOnly = true)
	public List<SetScore> geaendertSeit(long seit, int uid, boolean nurAktive) {
		String sql = "SELECT DISTINCT ms.nid, " + ScoreGewichte.summeSql("ms.score") + " AS score"
				+ " FROM mischungxl_scores ms JOIN node n ON ms.nid = n.nid"
				+ " WHERE ms.timestamp >= ? AND ms.uid = ?" + (nurAktive ? " AND n.status = 1" : "");
		return dsl.resultQuery(sql, gewichte.gewichte(uid), seit, uid)
				.fetch(r -> new SetScore(r.get(0, Integer.class), r.get(1, BigDecimal.class)));
	}

	/** Gewichteter Score eines Sets; bei den Standardgewichten die Summe der Teilwerte. */
	public record SetScore(int nid, BigDecimal score) {
	}
}
