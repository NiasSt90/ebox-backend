package de.zero.ebox.set;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Block D: stündlich der Speicher-Cleanup, je Lauf höchstens 100 Sets. Nur mit {@code ebox.jobs.cleanup.enabled=true}
 * ({@code EBOX_JOBS_CLEANUP_ENABLED}); zugleich muss Drupal ihn mit {@code MXL_JOBS_DISABLED=D} abgeben. Solange
 * {@code ebox.jobs.cleanup.trockenlauf} (Default) gilt, protokolliert er nur.
 */
@Component
@ConditionalOnBooleanProperty("ebox.jobs.cleanup.enabled")
class SpeicherCleanupJob {

	static final int JE_LAUF = 100;

	private final SpeicherCleanup cleanup;

	SpeicherCleanupJob(SpeicherCleanup cleanup) {
		this.cleanup = cleanup;
	}

	@Scheduled(cron = "${ebox.jobs.cleanup.cron}")
	@SchedulerLock(name = "cleanup", lockAtMostFor = "PT30M")
	void laufen() {
		cleanup.laufen(JE_LAUF);
	}
}
