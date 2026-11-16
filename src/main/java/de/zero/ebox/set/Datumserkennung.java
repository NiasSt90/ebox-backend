package de.zero.ebox.set;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Erkennt das Aufnahmedatum im Titel eines Sets – Nachbau von Drupals {@code SetHelper::determinePlausibleDate}.
 * <p>
 * Probiert alle Muster (Tag/Monat/Jahr in verschiedenen Reihenfolgen, Monat als Zahl oder englischer Name, Jahr zwei-
 * oder vierstellig) und nimmt das jüngste Datum, das in der Vergangenheit liegt; das Datum fällt dabei aus dem Titel.
 * Wie in PHP ohne {@code /u} arbeiten die Muster auf Bytes (UTF-8), {@code /i} und {@code \w} nur für ASCII; ein
 * ungültiger Tag läuft wie bei PHPs {@code DateTime::createFromFormat} in den Folgemonat über.
 */
public final class Datumserkennung {

	/** Erkanntes Datum (Mitternacht in der Zeitzone, Unix-Sekunden) und der Titel ohne das Datum. */
	public record Treffer(long zeitpunkt, String titel) {
	}

	private record Muster(Pattern suche, String ersetzung, String format) {
	}

	private static final List<Muster> MUSTER = muster();

	private Datumserkennung() {
	}

	public static Optional<Treffer> erkenne(String titel, Instant jetzt, ZoneId zone) {
		String bytes = new String(titel.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
		// wie $possible_dates[$diffToNow]: gleicher Abstand → spätere Regel gewinnt; ksort → kleinster Abstand zuerst
		TreeMap<Long, Treffer> moeglich = new TreeMap<>();
		for (Muster m : MUSTER) {
			String ergebnis = m.suche.matcher(bytes).replaceAll(m.ersetzung);
			if (ergebnis.equals(bytes)) {
				continue;
			}
			String[] teile = ergebnis.split(":", 2);
			LocalDate datum = datum(teile[0], m.format);
			long zeitpunkt = datum.atStartOfDay(zone).toEpochSecond();
			long abstand = jetzt.getEpochSecond() - zeitpunkt;
			if (abstand > 0) {
				String rest = teile.length > 1 ? teile[1] : "";
				moeglich.put(abstand, new Treffer(zeitpunkt,
						new String(rest.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8)));
			}
		}
		return moeglich.isEmpty() ? Optional.empty() : Optional.of(moeglich.firstEntry().getValue());
	}

	/** {@code DateTime::createFromFormat('Y-?-?', …)} mit Überlauf des Tages. */
	private static LocalDate datum(String text, String format) {
		String[] teile = text.split("-", 3);
		int jahr = Integer.parseInt(teile[0]);
		int monat = switch (format.charAt(2)) {
			case 'F', 'M' -> monatAusName(teile[1]);
			default -> Integer.parseInt(teile[1]);
		};
		int tag = Integer.parseInt(teile[2]);
		return LocalDate.of(jahr, monat, 1).plusDays(tag - 1L);
	}

	private static int monatAusName(String name) {
		String klein = name.toLowerCase(Locale.ROOT);
		for (int m = 1; m <= 12; m++) {
			String voll = java.time.Month.of(m).getDisplayName(TextStyle.FULL, Locale.ENGLISH).toLowerCase(Locale.ROOT);
			if (voll.equals(klein) || voll.substring(0, 3).equals(klein)) {
				return m;
			}
		}
		throw new IllegalArgumentException("Monat: " + name);
	}

	private static List<Muster> muster() {
		List<String> f = new ArrayList<>();
		List<String> m = new ArrayList<>();
		for (int i = 1; i <= 12; i++) {
			String name = java.time.Month.of(i).getDisplayName(TextStyle.FULL, Locale.ENGLISH);
			f.add(name);
			m.add(name.substring(0, 3));
		}
		Map<String, String> r = Map.of(
				"F", String.join("|", f),
				"M", String.join("|", m),
				"year2", "[0-9]{2}",
				"year4", "(19|20)[0-9]{2}",
				"month", "[1-9]|10|11|12",
				"month2", "0[1-9]|10|11|12",
				"day", "[1-9]|[1-2][0-9]|30|31",
				"day2", "0[1-9]|[1-2][0-9]|30|31");
		String pre = "(.*[^0-9]|^)";
		String post = "($|[^0-9].*)";
		String postW = "($|[^\\w].*)";
		String post2 = "($|[^0-9\\.].*)";
		List<Muster> liste = new ArrayList<>();
		// Reihenfolge und Ersetzungen wie in SetHelper.php (ids 1 … 10M)
		liste.add(muster(pre + "(" + r.get("day") + ")[^0-9](" + r.get("month") + ")[^0-9](" + r.get("year4") + ")" + post, "$4-$3-$2:$1 $6", "Y-n-j"));
		liste.add(muster(pre + "(" + r.get("day") + ")[^0-9](" + r.get("F") + ")[^0-9](" + r.get("year4") + ")" + post, "$4-$3-$2:$1 $6", "Y-F-j"));
		liste.add(muster(pre + "(" + r.get("day") + ")[^0-9](" + r.get("M") + ")[^0-9](" + r.get("year4") + ")" + post, "$4-$3-$2:$1 $6", "Y-M-j"));
		liste.add(muster(pre + "(" + r.get("month") + ")[^0-9](" + r.get("day") + ")[^0-9](" + r.get("year4") + ")" + post, "$4-$2-$3:$1 $6", "Y-n-j"));
		liste.add(muster(pre + "(" + r.get("M") + ")[^0-9](" + r.get("day") + ")[^0-9](" + r.get("year4") + ")" + post, "$4-$2-$3:$1 $6", "Y-M-j"));
		liste.add(muster(pre + "(" + r.get("F") + ")[^0-9](" + r.get("day") + ")[^0-9](" + r.get("year4") + ")" + post, "$4-$2-$3:$1 $6", "Y-F-j"));
		liste.add(muster(pre + "(" + r.get("year4") + ")[^0-9](" + r.get("month") + ")[^0-9](" + r.get("day") + ")" + post, "$2-$4-$5:$1 $6", "Y-n-j"));
		liste.add(muster(pre + "(" + r.get("year4") + ")[^0-9](" + r.get("F") + ")[^0-9](" + r.get("day") + ")" + post, "$2-$4-$5:$1 $6", "Y-F-j"));
		liste.add(muster(pre + "(" + r.get("year4") + ")[^0-9](" + r.get("M") + ")[^0-9](" + r.get("day") + ")" + post, "$2-$4-$5:$1 $6", "Y-M-j"));
		liste.add(muster(pre + "(" + r.get("year4") + ")[^0-9](" + r.get("day") + ")[^0-9](" + r.get("month") + ")" + post, "$2-$5-$4:$1 $6", "Y-n-j"));
		liste.add(muster(pre + "(" + r.get("year4") + ")[^0-9](" + r.get("day") + ")[^0-9](" + r.get("F") + ")" + postW, "$2-$5-$4:$1 $6", "Y-F-j"));
		liste.add(muster(pre + "(" + r.get("year4") + ")[^0-9](" + r.get("day") + ")[^0-9](" + r.get("M") + ")" + postW, "$2-$5-$4:$1 $6", "Y-M-j"));
		liste.add(muster(pre + "(" + r.get("day2") + ")[^0-9]?(" + r.get("month2") + ")[^0-9]?(" + r.get("year4") + ")" + post, "$4-$3-$2:$1 $6", "Y-m-d"));
		liste.add(muster(pre + "(" + r.get("day2") + ")[^0-9]?(" + r.get("F") + ")[^0-9]?(" + r.get("year4") + ")" + post, "$4-$3-$2:$1 $6", "Y-F-d"));
		liste.add(muster(pre + "(" + r.get("day2") + ")[^0-9]?(" + r.get("M") + ")[^0-9]?(" + r.get("year4") + ")" + post, "$4-$3-$2:$1 $6", "Y-M-d"));
		liste.add(muster(pre + "(" + r.get("month2") + ")[^0-9]?(" + r.get("day2") + ")[^0-9]?(" + r.get("year4") + ")" + post, "$4-$2-$3:$1 $6", "Y-m-d"));
		liste.add(muster(pre + "(" + r.get("F") + ")[^0-9]?(" + r.get("day2") + ")[^0-9]?(" + r.get("year4") + ")" + post, "$4-$2-$3:$1 $6", "Y-F-d"));
		liste.add(muster(pre + "(" + r.get("M") + ")[^0-9]?(" + r.get("day2") + ")[^0-9]?(" + r.get("year4") + ")" + post, "$4-$2-$3:$1 $6", "Y-M-d"));
		liste.add(muster(pre + "(" + r.get("year4") + ")[^0-9]?(" + r.get("month2") + ")[^0-9]?(" + r.get("day2") + ")" + post, "$2-$4-$5:$1 $6", "Y-m-d"));
		liste.add(muster(pre + "(" + r.get("year4") + ")[^0-9]?(" + r.get("F") + ")[^0-9]?(" + r.get("day2") + ")" + post, "$2-$4-$5:$1 $6", "Y-F-d"));
		liste.add(muster(pre + "(" + r.get("year4") + ")[^0-9]?(" + r.get("M") + ")[^0-9]?(" + r.get("day2") + ")" + post, "$2-$4-$5:$1 $6", "Y-M-d"));
		liste.add(muster(pre + "(" + r.get("year4") + ")[^0-9]?(" + r.get("day2") + ")[^0-9]?(" + r.get("month2") + ")" + post, "$2-$5-$4:$1 $6", "Y-m-d"));
		liste.add(muster(pre + "(" + r.get("year4") + ")[^0-9]?(" + r.get("day2") + ")[^0-9]?(" + r.get("F") + ")" + postW, "$2-$5-$4:$1 $6", "Y-F-d"));
		liste.add(muster(pre + "(" + r.get("year4") + ")[^0-9]?(" + r.get("day2") + ")[^0-9]?(" + r.get("M") + ")" + postW, "$2-$5-$4:$1 $6", "Y-M-d"));
		liste.add(muster(pre + "(" + r.get("day2") + ")[^0-9]?(" + r.get("month2") + ")[^0-9]?(" + r.get("year2") + ")" + post2, "20$4-$3-$2:$1 $5", "Y-m-d"));
		liste.add(muster(pre + "(" + r.get("day2") + ")[^0-9]?(" + r.get("F") + ")[^0-9]?(" + r.get("year2") + ")" + post2, "20$4-$3-$2:$1 $5", "Y-F-d"));
		liste.add(muster(pre + "(" + r.get("day2") + ")[^0-9]?(" + r.get("M") + ")[^0-9]?(" + r.get("year2") + ")" + post2, "20$4-$3-$2:$1 $5", "Y-M-d"));
		liste.add(muster(pre + "(" + r.get("day2") + ")[^0-9]?(" + r.get("month2") + ")[^0-9]?(" + r.get("year2") + ")" + post2, "19$4-$3-$2:$1 $5", "Y-m-d"));
		liste.add(muster(pre + "(" + r.get("day2") + ")[^0-9]?(" + r.get("F") + ")[^0-9]?(" + r.get("year2") + ")" + post2, "19$4-$3-$2:$1 $5", "Y-F-d"));
		liste.add(muster(pre + "(" + r.get("day2") + ")[^0-9]?(" + r.get("M") + ")[^0-9]?(" + r.get("year2") + ")" + post2, "19$4-$3-$2:$1 $5", "Y-M-d"));
		return List.copyOf(liste);
	}

	private static Muster muster(String regex, String ersetzung, String format) {
		// PHP ohne /s und /u: "." ohne \n, /i nur ASCII
		return new Muster(Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNIX_LINES), ersetzung, format);
	}

}
