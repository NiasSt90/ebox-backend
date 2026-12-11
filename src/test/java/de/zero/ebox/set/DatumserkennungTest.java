package de.zero.ebox.set;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Month;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Portiert aus {@code MXL/test/determinePlausibleDateTest.php}: jedes Format mit vielen Daten der Vergangenheit. */
class DatumserkennungTest {

	private static final ZoneId UTC = ZoneOffset.UTC;

	private static final Instant JETZT = Instant.now();

	/** PHP-Formate aus dem Test, je Regel-Gruppe; Kollisionen (Y.dF, YdF, Y.dM, YdM) wie dort ausgelassen. */
	private static final List<String> FORMATE = List.of(
			"j.n.Y", "j.F.Y", "j.M.Y", "n.j.Y", "F.j.Y", "M.j.Y", "Y.n.j", "Y.F.j", "Y.M.j", "Y.j.n", "Y.j.F", "Y.j.M",
			"d.m.Y", "dm.Y", "d.mY", "dmY", "d.F.Y", "dF.Y", "d.FY", "dFY", "d.M.Y", "dM.Y", "d.MY", "dMY",
			"m.d.Y", "md.Y", "m.dY", "mdY", "F.d.Y", "Fd.Y", "F.dY", "FdY", "M.d.Y", "Md.Y", "M.dY", "MdY",
			"Y.m.d", "Y.md", "Ym.d", "Ymd", "Y.F.d", "Y.Fd", "YF.d", "YFd", "Y.M.d", "Y.Md", "YM.d", "YMd",
			"Y.d.m", "Y.dm", "Yd.m", "Ydm", "Y.d.F", "Yd.F", "Y.d.M", "Yd.M",
			"d.m.y", "dm.y", "d.my", "dmy", "d.F.y", "dF.y", "d.Fy", "dFy", "d.M.y", "dM.y", "d.My", "dMy");

	static Stream<Arguments> daten() {
		List<Arguments> faelle = new ArrayList<>();
		for (String format : FORMATE) {
			for (LocalDate datum : testdaten()) {
				faelle.add(Arguments.of(format, datum));
			}
		}
		return faelle.stream();
	}

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("daten")
	void erkenntDatumUndEntferntEs(String format, LocalDate datum) {
		String titel = "VA-House Vip (" + php(format, datum) + ")";

		assertThat(Datumserkennung.erkenne(titel, JETZT, UTC)).get()
				.isEqualTo(new Datumserkennung.Treffer(datum.atStartOfDay(UTC).toEpochSecond(), "VA-House Vip ( )"));
	}

	@Test
	void ohneDatumKeinTreffer() {
		assertThat(Datumserkennung.erkenne("nova kestrel - live at somewhere", JETZT, UTC)).isEmpty();
		assertThat(Datumserkennung.erkenne("", JETZT, UTC)).isEmpty();
	}

	@Test
	void zukunftZaehltNicht() {
		LocalDate morgen = LocalDate.ofInstant(JETZT, UTC).plusDays(400);
		assertThat(Datumserkennung.erkenne("set " + morgen, JETZT, UTC)).isEmpty();
	}

	@Test
	void juengstesDatumGewinntUndUebergelaufenerTag() {
		assertThat(Datumserkennung.erkenne("a 2010-01-05 b 2012-03-04 c", JETZT, UTC)).get()
				.extracting(Datumserkennung.Treffer::zeitpunkt)
				.as("auch als Jahr-Tag-Monat lesbar; 3. April ist jünger als 4. März (wie PHP)")
				.isEqualTo(LocalDate.of(2012, 4, 3).atStartOfDay(UTC).toEpochSecond());
		assertThat(Datumserkennung.erkenne("x 31.2.2014", JETZT, UTC)).get()
				.extracting(Datumserkennung.Treffer::zeitpunkt)
				.as("wie createFromFormat: 31.2. → 3.3.").isEqualTo(LocalDate.of(2014, 3, 3).atStartOfDay(UTC).toEpochSecond());
	}

	@Test
	void umlauteBleibenErhalten() {
		assertThat(Datumserkennung.erkenne("Größte Nacht – 24.12.2015 Köln", JETZT, UTC)).get()
				.isEqualTo(new Datumserkennung.Treffer(LocalDate.of(2015, 12, 24).atStartOfDay(UTC).toEpochSecond(),
						"Größte Nacht –   Köln"));
	}

	/** {@code generateTestDates()}: die letzten 31 Tage und je sechs Tage der letzten 21 Jahre. */
	private static List<LocalDate> testdaten() {
		LocalDate heute = LocalDate.ofInstant(JETZT, UTC);
		List<LocalDate> daten = new ArrayList<>();
		for (int tag = 1; tag <= 31; tag++) {
			hinzufuegen(heute.minusDays(tag), daten, heute);
		}
		for (int jahr = 0; jahr <= 20; jahr++) {
			for (int tag5 = 1; tag5 <= 6; tag5++) {
				hinzufuegen(heute.minusYears(jahr).minusDays(tag5 * 5L), daten, heute);
			}
		}
		return daten;
	}

	/** Nur eindeutige Daten: die vertauschte Tag/Monat-Angabe wäre nicht jünger oder läge nach heute (heute zählt als gültig). */
	private static void hinzufuegen(LocalDate datum, List<LocalDate> daten, LocalDate heute) {
		if (datum.getDayOfMonth() > 12) {
			daten.add(datum);
			return;
		}
		LocalDate vertauscht = LocalDate.of(datum.getYear(), datum.getDayOfMonth(), datum.getMonthValue());
		if (!vertauscht.isAfter(datum) || vertauscht.isAfter(heute)) {
			daten.add(datum);
		}
	}

	private static String php(String format, LocalDate d) {
		StringBuilder s = new StringBuilder();
		for (char c : format.toCharArray()) {
			s.append(switch (c) {
				case 'j' -> String.valueOf(d.getDayOfMonth());
				case 'd' -> String.format("%02d", d.getDayOfMonth());
				case 'n' -> String.valueOf(d.getMonthValue());
				case 'm' -> String.format("%02d", d.getMonthValue());
				case 'Y' -> String.valueOf(d.getYear());
				case 'y' -> String.format("%02d", d.getYear() % 100);
				case 'F' -> Month.of(d.getMonthValue()).getDisplayName(TextStyle.FULL, Locale.ENGLISH);
				case 'M' -> Month.of(d.getMonthValue()).getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
				default -> String.valueOf(c);
			});
		}
		return s.toString();
	}
}
