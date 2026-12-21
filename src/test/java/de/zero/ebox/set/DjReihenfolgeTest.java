package de.zero.ebox.set;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** mehrere-djs/01: Haupt-DJ vorn, erwähnte DJs hinter „ - “ nur mit Signal. */
class DjReihenfolgeTest {

	static final Map<Integer, String> NAMEN = Map.of(1, "nick clark", 2, "way out west", 3, "spencer brown", 4, "dosem",
			5, "joris voorn");

	private static DjReihenfolge.Ergebnis ordnen(String titel, Integer... nids) {
		return DjReihenfolge.ordnen(titel, List.of(nids), NAMEN);
	}

	@Test
	void trackliste() {
		DjReihenfolge.Ergebnis e = ordnen("${1} (coldwired music) - december 2026 selection (featuring ${2}, ${4}, ${3})", 2, 3, 4, 1);
		assertThat(e.nids()).containsExactly(1);
		assertThat(e.replacetitle())
				.isEqualTo("${1} (coldwired music) - december 2026 selection (featuring way out west, dosem, spencer brown)");
	}

	@Test
	void reihenfolgeNachPositionVorDemTrenner() {
		assertThat(ordnen("${5} b2b ${3} - live at somewhere", 3, 5).nids()).containsExactly(5, 3);
		assertThat(ordnen("${5} & ${3} - podcast 12", 3, 5).nids()).containsExactly(5, 3);
	}

	@Test
	void signaleHinterDemTrenner() {
		assertThat(ordnen("${1} - live with ${2} & ${3}", 2, 3, 1).nids()).containsExactly(1, 2, 3);
		assertThat(ordnen("${1} - podcast 5 guest mix by ${4}", 4, 1).nids()).containsExactly(1, 4);
		assertThat(ordnen("${1} - podcast 5 ${4} guest mix", 4, 1).nids()).containsExactly(1, 4);
		assertThat(ordnen("${1} - radio show b2b ${5}", 5, 1).nids()).containsExactly(1, 5);
		assertThat(ordnen("${1} - show 7 guests: ${5}, ${3}", 3, 5, 1).nids()).containsExactly(1, 5, 3);
	}

	@Test
	void ohneSignalVerworfenKetteNurNachGezaehltemDj() {
		assertThat(ordnen("${1} - selection ${2}, ${3}", 2, 3, 1).nids()).containsExactly(1);
		assertThat(ordnen("${1} - withdrawn ${2}", 2, 1).nids()).as("„with“ nur als Wort").containsExactly(1);
	}

	@Test
	void ohneDjVorDemTrennerWieBisher() {
		assertThat(ordnen("anjunadeep edition 400 - ${3}", 3).nids()).containsExactly(3);
		assertThat(ordnen("selection (featuring ${2}, ${3})", 3, 2).nids()).as("ohne Trenner").containsExactly(2, 3);
	}

	@Test
	void nichtImTitelHinten() {
		assertThat(ordnen("${5} - x", 9, 5).nids()).containsExactly(5, 9);
	}
}
