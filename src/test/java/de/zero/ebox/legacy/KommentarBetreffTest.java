package de.zero.ebox.legacy;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class KommentarBetreffTest {

	@Test
	void abgeleitetWieDrupal() {
		assertThat(KommentarController.abgeleiteterBetreff("<b>Fett</b> &amp; kurz")).isEqualTo("Fett & kurz");
		assertThat(KommentarController.abgeleiteterBetreff("Ein ziemlich langer Kommentar ohne eigenen Betreff"))
				.as("wortweise auf 29 Zeichen").isEqualTo("Ein ziemlich langer Kommentar");
		assertThat(KommentarController.abgeleiteterBetreff("Ein ziemlich langer Kommentartext ohne Betreff"))
				.isEqualTo("Ein ziemlich langer");
		assertThat(KommentarController.abgeleiteterBetreff("Donaudampfschifffahrtsgesellschaftskapitän"))
				.hasSize(29);
		assertThat(KommentarController.abgeleiteterBetreff("<p></p>")).isEqualTo("(No subject)");
	}
}
