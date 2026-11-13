package de.zero.ebox.score;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Block C: stündlicher Score-Neuaufbau. Nur mit {@code ebox.jobs.score.enabled=true}
 * ({@code EBOX_JOBS_SCORE_ENABLED}); zugleich muss Drupal ihn mit {@code MXL_JOBS_DISABLED=C} abgeben.
 */
@Component
@ConditionalOnBooleanProperty("ebox.jobs.score.enabled")
class ScoreJob {

	private final ScoreNeuaufbau neuaufbau;

	ScoreJob(ScoreNeuaufbau neuaufbau) {
		this.neuaufbau = neuaufbau;
	}

	@Scheduled(cron = "${ebox.jobs.score.cron}")
	@SchedulerLock(name = "score")
	void laufen() {
		neuaufbau.alleNeu();
	}
}
