package de.zero.ebox.artist;

import java.util.EnumMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Block B: jede Minute bis zu 100 fällige Artists mit Deezer und MusicBrainz abgleichen, mit Pause zwischen den Artists (Drupal: 1 s).
 * Nur mit {@code ebox.jobs.artistabgleich.enabled=true} ({@code EBOX_JOBS_ARTISTABGLEICH_ENABLED}); zugleich muss
 * Drupal ihn mit {@code MXL_JOBS_DISABLED=B} abgeben. Mit {@code ebox.artistquellen.aktiv=false} tut er nichts.
 */
@Component
@ConditionalOnBooleanProperty("ebox.jobs.artistabgleich.enabled")
class ArtistAbgleichJob {

	static final int JE_LAUF = 100;

	private static final Logger log = LoggerFactory.getLogger(ArtistAbgleichJob.class);

	private final ArtistAbgleich abgleich;

	private final ArtistQuellenProperties quellen;

	private final long pauseMillis;

	ArtistAbgleichJob(ArtistAbgleich abgleich, ArtistQuellenProperties quellen,
			@Value("${ebox.jobs.artistabgleich.pause:1s}") java.time.Duration pause) {
		this.abgleich = abgleich;
		this.quellen = quellen;
		this.pauseMillis = pause.toMillis();
	}

	@Scheduled(cron = "${ebox.jobs.artistabgleich.cron}")
	@SchedulerLock(name = "artistabgleich", lockAtMostFor = "PT30M")
	void laufen() throws InterruptedException {
		if (!quellen.aktiv()) {
			log.warn("Block B eingeschaltet, aber ebox.artistquellen.aktiv=false – kein Abgleich");
			return;
		}
		Map<ArtistAbgleich.Ergebnis, Integer> zaehler = new EnumMap<>(ArtistAbgleich.Ergebnis.class);
		for (int nid : abgleich.faellige(JE_LAUF)) {
			try {
				zaehler.merge(abgleich.abgleichen(nid), 1, Integer::sum);
			}
			catch (RuntimeException e) {
				log.error("Artist-Abgleich nid {} fehlgeschlagen", nid, e);
			}
			Thread.sleep(pauseMillis);
		}
		if (!zaehler.isEmpty()) {
			log.info("Block B: {}", zaehler);
		}
	}
}
