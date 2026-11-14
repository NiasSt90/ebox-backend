package de.zero.ebox.user;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Cookie-Domain wie {@code conf_init()} in Drupal 6. */
class DrupalPropertiesCookieTest {

	@Test
	void domainWieDrupal() {
		assertThat(domain("https://www.dj-junkies.de")).isEqualTo("dj-junkies.de");
		assertThat(domain("https://test.dj-junkies.de")).isEqualTo("test.dj-junkies.de");
		assertThat(domain("http://localhost:8080")).isNull();
		assertThat(domain("http://127.0.0.1:8080")).isNull();
		// ".dj-junkies.de" hat zwei Punkte: Drupal setzt die Domain
		assertThat(domain("https://dj-junkies.de")).isEqualTo("dj-junkies.de");
		assertThat(new DrupalProperties("https://www.dj-junkies.de", "dj-junkies.de", null).sessionCookieDomain()).isNull();
		assertThat(new DrupalProperties("https://www.dj-junkies.de", ".dj-junkies.de", null).sessionCookieDomain())
				.isEqualTo("dj-junkies.de");
	}

	private static String domain(String baseUrl) {
		return new DrupalProperties(baseUrl, null, null).sessionCookieDomain();
	}
}
