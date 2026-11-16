package de.zero.ebox.set;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.zero.ebox.node.PhpText;

/** Erwartungen aus Drupal (PHP 8.4 im mischungxl-Image) bzw. {@code MXL/test/MischungxlNodeTest.php}. */
class TitelRegelnTest {

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			a b a b | a b
			nova kestrel - deep session - nova kestrel - deep session | nova kestrel - deep session -
			x y z x y z x y z | x y z
			live at live at live at the club | live at the club
			markus schulz markus schulz - global dj broadcast global dj broadcast | markus schulz - global dj broadcast
			a a a a a a a a | a a
			eins zwei drei eins zwei | eins zwei drei
			Markus Schulz - Live @ Halle 4 | Markus Schulz - Live @ Halle 4
			""")
	void wortDuplikateWieDrupal(String titel, String erwartet) {
		assertThat(SetAufbereitung.wortDuplikateEntfernen(titel)).isEqualTo(erwartet);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', nullValues = "-", textBlock = """
			Markus Schulz - Live @ Halle 4 | Markus Schulz
			Markus Schulz Hans - Live @ Halle 4 | Markus Schulz Hans
			Markus - Live @ Halle 4 | Markus
			Markus32? - Live @ Halle 4 | -
			Ma - Live @ Halle 4 | -
			Ma maus - Live @ Halle 4 | -
			Größe Fünf - test | Größe Fünf
			nova kestrel - deep session - nova kestrel - deep session | nova kestrel
			""")
	void artistMusterWieDrupal(String titel, String erwartet) {
		assertThat(SetAufbereitung.artistNamenAusTitel(titel)).isEqualTo(erwartet == null ? List.of() : List.of(erwartet));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			'. - nova -_ /' | nova
			'\\\\x\\\\' | x
			""")
	void raenderWieTrimSigns(String titel, String erwartet) {
		assertThat(PhpText.trim(titel, "\t .-_/\\")).isEqualTo(erwartet);
	}
}
