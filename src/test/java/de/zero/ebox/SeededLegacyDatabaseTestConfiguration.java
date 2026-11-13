package de.zero.ebox;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/**
 * Wie {@link LegacyDatabaseTestConfiguration}, lädt nach dem Legacy-Schema zusätzlich den
 * Seed-Datensatz {@code src/test/resources/db/seed.sql} (Übersicht im Kopf der Datei).
 */
@TestConfiguration(proxyBeanMethods = false)
public class SeededLegacyDatabaseTestConfiguration {

	@Bean
	@ServiceConnection
	PostgreSQLContainer legacyPostgres() {
		return LegacyDatabaseTestConfiguration.legacyPostgresContainer()
				.withCopyFileToContainer(
						MountableFile.forClasspathResource("db/seed.sql"),
						"/docker-entrypoint-initdb.d/02-seed.sql");
	}
}
