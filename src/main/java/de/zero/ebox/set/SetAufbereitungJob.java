package de.zero.ebox.set;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.jooq.DSLContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import de.zero.ebox.artist.ArtistBereinigung;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Block A: jede Minute Artist-Bereinigung und Set-Aufbereitung der Sets mit {@code need_update} – je höchstens 100, in
 * der Reihenfolge von Drupals {@code mxl-cron2m.php}. Nur mit {@code ebox.jobs.setaufbereitung.enabled=true}
 * ({@code EBOX_JOBS_SETAUFBEREITUNG_ENABLED}); zugleich muss Drupal ihn mit {@code MXL_JOBS_DISABLED=A} abgeben.
 * <p>
 * Anders als Drupal löscht das Neu-Speichern nie Dateien. Sets, deren Aufbereitung wegen Last.fm offen bleibt, kommen
 * erst nach einer Stunde wieder dran, damit sie die anderen nicht blockieren.
 */
@Component
@ConditionalOnBooleanProperty("ebox.jobs.setaufbereitung.enabled")
class SetAufbereitungJob {

	static final int JE_LAUF = 100;

	static final Duration ZURUECKSTELLEN = Duration.ofHours(1);

	private static final Logger log = LoggerFactory.getLogger(SetAufbereitungJob.class);

	private final ArtistBereinigung bereinigung;

	private final SetSchreiber schreiber;

	private final DSLContext dsl;

	/** nid → frühester nächster Versuch (nur im Speicher; nach einem Neustart sofort). */
	private final Map<Integer, Instant> zurueckgestellt = new ConcurrentHashMap<>();

	SetAufbereitungJob(ArtistBereinigung bereinigung, SetSchreiber schreiber, DSLContext dsl) {
		this.bereinigung = bereinigung;
		this.schreiber = schreiber;
		this.dsl = dsl;
	}

	@Scheduled(cron = "${ebox.jobs.setaufbereitung.cron}")
	@SchedulerLock(name = "setaufbereitung", lockAtMostFor = "PT10M")
	void laufen() {
		int artists = 0;
		for (int nid : bereinigung.unbenutzte(JE_LAUF)) {
			artists += loeschen(nid);
		}
		for (int nid : bereinigung.unzulaessige(JE_LAUF)) {
			artists += loeschen(nid);
		}
		Instant jetzt = Instant.now();
		zurueckgestellt.values().removeIf(bis -> bis.isBefore(jetzt));
		List<Integer> sets = dsl.resultQuery("""
				SELECT nid FROM mischungxl_nodes WHERE need_update AND nid <> ALL(?) ORDER BY nid LIMIT ?""",
				(Object) zurueckgestellt.keySet().toArray(Integer[]::new), JE_LAUF).fetch(0, Integer.class);
		int offen = 0;
		for (int nid : sets) {
			try {
				if (schreiber.neuAufbereiten(nid).artistErkennungOffen()) {
					zurueckgestellt.put(nid, jetzt.plus(ZURUECKSTELLEN));
					offen++;
				}
			}
			catch (RuntimeException e) {
				log.error("Set-Aufbereitung nid {} fehlgeschlagen", nid, e);
				zurueckgestellt.put(nid, jetzt.plus(ZURUECKSTELLEN));
			}
		}
		if (artists > 0 || !sets.isEmpty()) {
			log.info("Block A: {} Artists gelöscht, {} Sets aufbereitet ({} wegen Last.fm zurückgestellt)", artists,
					sets.size(), offen);
		}
	}

	private int loeschen(int nid) {
		try {
			return bereinigung.loeschen(nid) ? 1 : 0;
		}
		catch (RuntimeException e) {
			log.error("Artist nid {} nicht gelöscht", nid, e);
			return 0;
		}
	}
}
