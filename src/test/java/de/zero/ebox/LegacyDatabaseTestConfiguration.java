package de.zero.ebox;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/**
 * Postgres 17.5 wie live, initialisiert mit dem Legacy-Schema von mischungxl (ohne Daten).
 * Eigentümer der Drupal-Objekte im Dump ist "mt", daher derselbe Nutzer.
 *
 * @see SeededLegacyDatabaseTestConfiguration Variante mit Seed-Datensatz
 */
@TestConfiguration(proxyBeanMethods = false)
public class LegacyDatabaseTestConfiguration {

	@Bean
	@ServiceConnection
	PostgreSQLContainer legacyPostgres() {
		return legacyPostgresContainer();
	}

	/** Container mit leerem Legacy-Schema; Init-Skripte laufen in alphabetischer Reihenfolge. */
	static PostgreSQLContainer legacyPostgresContainer() {
		return new PostgreSQLContainer("postgres:17.5")
				.withUsername("mt")
				.withDatabaseName("www_dj_junkies_de")
				.withCopyFileToContainer(
						MountableFile.forClasspathResource("db/legacy-schema.sql"),
						"/docker-entrypoint-initdb.d/01-legacy-schema.sql");
	}
}
