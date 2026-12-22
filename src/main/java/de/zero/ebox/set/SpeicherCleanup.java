package de.zero.ebox.set;

import java.time.Instant;
import java.util.List;

import org.jooq.DSLContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import de.zero.ebox.media.Storage;
import de.zero.ebox.media.Storage.Bereich;

/**
 * Speicher-Cleanup (Block D): Ist das Storage voller als die Grenze, werden Import-Sets ohne Interesse (kein Bookmark,
 * keine gute Vote, kein gut bewerteter Artist) deaktiviert und ihre Dateien gelöscht – wie Drupals
 * {@code cleanupNodesIfDiskspaceLow}, aber:
 * <ul>
 * <li>gemessen wird über die Datenbank (Summe der Dateigrößen der Tracks aktiver Sets) statt {@code drivestats.ini};
 * deaktivierte Sets zählen nicht: Drupals Cleanup hat ihre Dateien gelöscht, die Track-Zeilen aber stehen lassen (live
 * 12/2026: alle Zeilen 9551 GB, aktive 5674 GB bei 5,7 TB belegt). Von Hand deaktivierte Sets behalten ihre Dateien,
 * zählen aber ebenfalls nicht;</li>
 * <li>Import-Sets erkennt er an Herkunft, {@code mxltype} oder Importer-Konto statt nur an uid 85/171; hochgeladene
 * Sets nie;</li>
 * <li>die Track-Zeilen gehen mit den Dateien (deaktivierte Sets behalten sonst ihre Dateien, E6-Spec);</li>
 * <li>Sets, die nur im read-only Fallback liegen (test), werden nur protokolliert.</li>
 * </ul>
 */
@Service
public class SpeicherCleanup {

	static final long GB = 1024L * 1024 * 1024;

	private static final Logger log = LoggerFactory.getLogger(SpeicherCleanup.class);

	private final DSLContext dsl;

	private final Storage storage;

	private final DrupalVariablen variablen;

	private final SetSchreiber schreiber;

	private final long grenzeGb;

	private final Integer[] importKonten;

	private final boolean trockenlauf;

	public SpeicherCleanup(DSLContext dsl, Storage storage, DrupalVariablen variablen, SetSchreiber schreiber,
			@Value("${ebox.jobs.cleanup.grenze-gb:0}") long grenzeGb,
			@Value("${ebox.jobs.cleanup.import-konten:85,171}") List<Integer> importKonten,
			@Value("${ebox.jobs.cleanup.trockenlauf:true}") boolean trockenlauf) {
		this.dsl = dsl;
		this.storage = storage;
		this.variablen = variablen;
		this.schreiber = schreiber;
		this.grenzeGb = grenzeGb;
		this.importKonten = importKonten.toArray(Integer[]::new);
		this.trockenlauf = trockenlauf;
	}

	/** Belegter Speicher in GB (gerundet wie Drupal). */
	@Transactional(readOnly = true)
	public long belegtGb() {
		return Math.round(belegtBytes() / (double) GB);
	}

	/** Summe der Dateigrößen der Tracks aktiver Sets. */
	@Transactional(readOnly = true)
	long belegtBytes() {
		Long bytes = dsl.resultQuery("""
				SELECT coalesce(sum(t.filesize::bigint), 0)
				  FROM mischungxl_nodes_tracks t JOIN node n ON n.nid = t.nid AND n.status = 1""").fetchOne(0, Long.class);
		return bytes == null ? 0 : bytes;
	}

	/** Grenze in GB: Konfiguration, sonst Drupal-Variable {@code mischungxl_maxspace} (Default 2000). */
	public long grenzeGb() {
		return grenzeGb > 0 ? grenzeGb : variablen.ganzzahl("mischungxl_maxspace", 2000);
	}

	/** Kandidaten wie {@code view_mischungxl_nodes_to_delete}, ohne uid-Bindung, nie hochgeladene Sets. */
	@Transactional(readOnly = true)
	public List<Integer> kandidaten(int limit) {
		return dsl.resultQuery("""
				SELECT n.nid
				  FROM node n
				  JOIN mischungxl_nodes mn ON mn.nid = n.nid
				  JOIN (SELECT t.nid, CASE WHEN count(*) > 2 AND n2.created < extract(epoch FROM now() - interval '21 days')
				                           THEN 100 ELSE 1 END AS prioritaet
				          FROM mischungxl_nodes_tracks t JOIN node n2 ON n2.nid = t.nid
				         GROUP BY t.nid, n2.created) p ON p.nid = n.nid
				  LEFT JOIN ebox.set_herkunft h ON h.nid = n.nid
				 WHERE n.status = 1
				   AND (h.herkunft IS NULL OR h.herkunft <> 'upload')
				   AND (h.herkunft = 'import' OR mn.mxltype IN ('rss', 'FileImport', 'BdmImport', 'SoundcloudImport')
				        OR n.uid = ANY(?))
				   AND n.nid NOT IN (SELECT nid FROM mischungxl_bookmarks)
				   AND n.nid NOT IN (SELECT nid FROM view_mischungxl_nids_good_voted)
				   AND NOT (coalesce(mn.artistnids, '{}') && coalesce((SELECT array_agg(artistnid) FROM view_mischungxl_dj_good_voted), '{}'))
				 ORDER BY p.prioritaet DESC, n.created, n.nid
				 LIMIT ?""", importKonten, limit).fetch(0, Integer.class);
	}

	/** Ein Lauf: über der Grenze bis zu {@code limit} Sets bereinigen. @return bereinigte Sets */
	public int laufen(int limit) {
		long belegt = belegtGb();
		long grenze = grenzeGb();
		if (belegt <= grenze) {
			log.info("Storage: {}/{} GB", belegt, grenze);
			return 0;
		}
		List<Integer> kandidaten = kandidaten(limit);
		log.warn("Storage über der Grenze ({}/{} GB): {} Sets {}", belegt, grenze, kandidaten.size(),
				trockenlauf ? "würden bereinigt (Trockenlauf)" : "werden bereinigt");
		int bereinigt = 0;
		for (int nid : kandidaten) {
			if (trockenlauf) {
				log.info("Trockenlauf: würde Set {} deaktivieren und seine Dateien löschen", nid);
			}
			else if (storage.nurImFallback(Bereich.SET, nid)) {
				log.info("Set {} liegt nur im read-only Fallback: nicht bereinigt", nid);
			}
			else {
				bereinigen(nid);
				bereinigt++;
			}
		}
		return bereinigt;
	}

	/** Deaktivieren, Track-Zeilen löschen, Dateien nach dem Commit löschen. */
	@Transactional
	public void bereinigen(int nid) {
		List<String> dateien = dsl.resultQuery("SELECT filepathrelative FROM mischungxl_nodes_tracks WHERE nid = ?", nid)
				.fetch(0, String.class);
		schreiber.statusSetzen(nid, 0);
		dsl.query("DELETE FROM mischungxl_nodes_tracks WHERE nid = ?", nid).execute();
		dsl.query("UPDATE node SET changed = ? WHERE nid = ?", (int) Instant.now().getEpochSecond(), nid).execute();
		Runnable loeschen = () -> {
			for (String pfad : dateien) {
				String name = pfad.substring(pfad.lastIndexOf('/') + 1);
				try {
					storage.loeschen(Bereich.SET, nid, name);
				}
				catch (RuntimeException e) {
					log.warn("Datei von Set {} nicht gelöscht: {}", nid, e.toString());
				}
			}
			log.info("Set {} bereinigt: deaktiviert, {} Dateien gelöscht", nid, dateien.size());
		};
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCommit() {
					loeschen.run();
				}
			});
		}
		else {
			loeschen.run();
		}
	}
}
