package de.zero.ebox.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import org.junit.jupiter.api.Test;

/** Cookie-Namen wie von Drupal 6 gebildet; Sollwerte aus research/drupal-auth-interna (1.3). */
class DrupalPropertiesTest {

	@Test
	void cookieNameAusBaseUrlJeUmgebung() {
		assertThat(cookieName("https://www.dj-junkies.de")).isEqualTo("SESSae12b7521cd9b8c8902e1282185d1b67");
		assertThat(cookieName("https://test.dj-junkies.de")).isEqualTo("SESSd00cf1920ea07e2845b40935ee58e292");
		assertThat(cookieName("http://dev.dj-junkies.local")).isEqualTo("SESS09a78a9e77c326464477c6ed48408402");
	}

	@Test
	void schemaZaehltNichtPortUndPfadSchon() {
		assertThat(cookieName("http://www.dj-junkies.de")).isEqualTo(cookieName("https://www.dj-junkies.de"));
		assertThat(cookieName("http://localhost:8080")).isEqualTo("SESS9f5ffc7a10e0bad054458b089947ce2f");
		assertThat(cookieName("http://localhost")).isNotEqualTo(cookieName("http://localhost:8080"));
	}

	@Test
	void cookieDomainErsetztBaseUrl() {
		assertThat(new DrupalProperties("https://irgendwas.example", "www.dj-junkies.de", null).effektiverSessionCookieName())
				.isEqualTo("SESSae12b7521cd9b8c8902e1282185d1b67");
	}

	@Test
	void festerNameUeberschreibt() {
		assertThat(new DrupalProperties("https://www.dj-junkies.de", null, "SESSfest").effektiverSessionCookieName())
				.isEqualTo("SESSfest");
	}

	@Test
	void ohneBaseUrlStartfehler() {
		assertThatIllegalStateException().isThrownBy(() -> new DrupalProperties(null, null, null).effektiverSessionCookieName());
	}

	private static String cookieName(String baseUrl) {
		return new DrupalProperties(baseUrl, null, null).effektiverSessionCookieName();
	}
}
