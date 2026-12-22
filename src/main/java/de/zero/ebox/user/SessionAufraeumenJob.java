package de.zero.ebox.user;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Stündlich abgelaufene Legacy-Sessions löschen (E7/06). Unabhängig von Drupal: dessen {@code sess_gc} lief nie, und
 * gelöscht wird nur, was ebox-backend ohnehin nicht mehr annimmt.
 */
@Component
@ConditionalOnBooleanProperty("ebox.jobs.sessions.enabled")
class SessionAufraeumenJob {

	private static final Logger log = LoggerFactory.getLogger(SessionAufraeumenJob.class);

	private final DrupalSessions sessions;

	SessionAufraeumenJob(DrupalSessions sessions) {
		this.sessions = sessions;
	}

	@Scheduled(cron = "${ebox.jobs.sessions.cron}")
	@SchedulerLock(name = "sessions")
	void laufen() {
		int geloescht = sessions.abgelaufeneLoeschen();
		if (geloescht > 0) {
			log.info("Abgelaufene Sessions gelöscht: {}", geloescht);
		}
	}
}
