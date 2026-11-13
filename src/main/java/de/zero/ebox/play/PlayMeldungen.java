package de.zero.ebox.play;

import java.util.List;

import org.jooq.DSLContext;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code Play-Meldungen} wie Drupals {@code MxlDao::db_add_node_to_listening} (Recherche 3.6):
 * vollständiges Protokoll in {@code mischungxl_listening_log}, gezählte Plays in {@code mischungxl_listening}.
 */
@Service
public class PlayMeldungen {

	/** uid des Drupal-Superusers; seine Plays zählen nicht. */
	public static final int SUPERUSER = 1;

	/** {@code MINIMUM_MINUTES_BETWEEN_PLAYS}: kürzer gehörte Sets gelten als „kurz angespielt“. */
	static final long KURZ_ANGESPIELT_SEKUNDEN = 20 * 60;

	private static final long GLEICHER_PLAY_SEKUNDEN = 60 * 60;

	private final DSLContext dsl;

	public PlayMeldungen(DSLContext dsl) {
		this.dsl = dsl;
	}

	/**
	 * Gezählte Plays ab {@code seit} (Drupals Block „playing at the moment“: {@code LISTENING_SHOW_MINUTES} = 120),
	 * neueste zuerst; Plays ohne gültigen Nutzer behalten uid 0.
	 */
	@Transactional(readOnly = true)
	public List<LaufenderPlay> seit(long seit) {
		return dsl.resultQuery("""
				SELECT l.nid, l.uid, u.name, l.useragent, l.timestamp
				  FROM mischungxl_listening l
				  LEFT JOIN users u ON u.uid = l.uid
				 WHERE l.timestamp > ?
				 ORDER BY l.timestamp DESC, l.id DESC
				""", seit).fetch(r -> new LaufenderPlay(r.get(0, Integer.class), r.get(1, Integer.class), r.get(2, String.class),
				r.get(3, String.class), r.get(4, Long.class)));
	}

	/** Ein gezählter Play: wer ({@code name} leer für anonym) mit welchem Client wann welches Set. */
	public record LaufenderPlay(int nid, int uid, @Nullable String name, @Nullable String client, long zeitstempel) {
	}

	/**
	 * @return false für den Superuser (nichts geschrieben); sonst true. Für eine nid ohne Set schreibt Drupal
	 *         wegen der Fremdschlüssel nichts und antwortet trotzdem mit true – hier ebenso.
	 */
	@Transactional
	public boolean melden(int uid, int nid, String client, long zeitstempel) {
		if (uid == SUPERUSER) {
			return false;
		}
		Integer set = dsl.resultQuery("SELECT nid FROM mischungxl_nodes WHERE nid = ?", nid).fetchOne(0, Integer.class);
		if (set == null) {
			return true;
		}
		dsl.execute("DELETE FROM mischungxl_listening_log WHERE uid = ? AND nid = ? AND timestamp = ? AND useragent = ?", uid,
				nid, zeitstempel, client);
		dsl.execute("INSERT INTO mischungxl_listening_log (uid, nid, timestamp, useragent) VALUES (?, ?, ?, ?)", uid, nid,
				zeitstempel, client);
		Integer laufend = dsl.resultQuery(
				"SELECT count(*) FROM mischungxl_listening WHERE timestamp > ? AND nid = ? AND uid = ? AND useragent = ?",
				zeitstempel - GLEICHER_PLAY_SEKUNDEN, nid, uid, client).fetchOne(0, Integer.class);
		if (laufend == null || laufend == 0) {
			dsl.execute("DELETE FROM mischungxl_listening WHERE timestamp > ? AND uid = ? AND useragent = ?",
					zeitstempel - KURZ_ANGESPIELT_SEKUNDEN, uid, client);
			dsl.execute("INSERT INTO mischungxl_listening (uid, nid, timestamp, useragent) VALUES (?, ?, ?, ?)", uid, nid,
					zeitstempel, client);
		}
		return true;
	}
}
