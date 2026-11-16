package de.zero.ebox.legacy;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/** Typumwandlungen mit PHP-Semantik, wie Drupal sie auf Request-Parameter anwendet. */
final class Php {

	/** Führender numerischer Anteil, wie PHP ihn bei {@code (int)}/Arithmetik auf Strings liest. */
	private static final Pattern NUMERISCHER_ANFANG = Pattern.compile("^[ \\t\\n\\r\\v\\f]*([+-]?(\\d+(\\.\\d*)?|\\.\\d+)([eE][+-]?\\d+)?)");

	private Php() {
	}

	/**
	 * {@code (int)$wert}: führender numerischer Anteil, abgeschnitten; sonst 0.
	 * Beispiele: {@code "1731400000.123"} → 1731400000, {@code "12abc"} → 12, {@code "abc"} → 0.
	 */
	static long alsInt(@Nullable String wert) {
		Double zahl = numerischerAnfang(wert);
		if (zahl == null || zahl.isNaN()) {
			return 0;
		}
		if (zahl >= Long.MAX_VALUE) {
			return Long.MAX_VALUE;
		}
		if (zahl <= Long.MIN_VALUE) {
			return Long.MIN_VALUE;
		}
		return zahl.longValue();
	}

	/**
	 * Wert, mit dem PHP 8 rechnet ({@code "12abc"} → 12 mit Warnung); {@code null}, wenn der String
	 * nicht mit einer Zahl beginnt – PHP 8 wirft dann einen {@code TypeError}.
	 */
	static @Nullable Double numerischerAnfang(@Nullable String wert) {
		if (wert == null) {
			return null;
		}
		Matcher m = NUMERISCHER_ANFANG.matcher(wert);
		return m.find() ? Double.valueOf(m.group(1)) : null;
	}

	/** PHP-8-{@code is_numeric}: Leerraum vorn/hinten erlaubt, sonst nur eine vollständige Zahl. */
	static boolean istNumerisch(@Nullable String wert) {
		return wert != null && wert.matches("[ \\t\\n\\r\\v\\f]*[+-]?(\\d+(\\.\\d*)?|\\.\\d+)([eE][+-]?\\d+)?[ \\t\\n\\r\\v\\f]*");
	}

	/** PHP-Wahrheitswert eines Strings ({@code if ($wert)}): falsch sind nur {@code null}, {@code ""} und {@code "0"}. */
	static boolean wahr(@Nullable String wert) {
		return wert != null && !wert.isEmpty() && !wert.equals("0");
	}

	/**
	 * PHP-8-Vergleich {@code $wert == 0} für einen Request-Parameter: numerische Strings werden als Zahl
	 * verglichen, alle anderen als String mit {@code "0"} (also nur gleich, wenn der String {@code "0"} ist).
	 */
	static boolean gleichNull(@Nullable String wert) {
		if (wert == null) {
			return true;
		}
		if (istNumerisch(wert)) {
			return Double.parseDouble(wert.strip()) == 0;
		}
		return wert.equals("0");
	}

	/**
	 * {@code filter_var($wert, FILTER_VALIDATE_INT, FILTER_NULL_ON_FAILURE)}: Leerraum vorn/hinten
	 * erlaubt, Vorzeichen erlaubt, keine führenden Nullen, kein Bruch; sonst {@code null}.
	 */
	static @Nullable Long alsGueltigeGanzzahl(@Nullable String wert) {
		if (wert == null) {
			return null;
		}
		String text = wert.replaceAll("^[ \\t\\n\\r\\x0B\\x00]+|[ \\t\\n\\r\\x0B\\x00]+$", "");
		if (!text.matches("[+-]?(0|[1-9]\\d*)")) {
			return null;
		}
		try {
			return Long.parseLong(text.startsWith("+") ? text.substring(1) : text);
		}
		catch (NumberFormatException e) {
			return null;
		}
	}

	/**
	 * Wert, den PostgreSQL aus einem roh ins SQL verketteten Parameter liest ({@code LIMIT 5},
	 * {@code created < 1.5e9}): eine Zahl mit optionalem Vorzeichen und Leerraum; sonst {@code null}
	 * (Drupal baut dann ungültiges SQL).
	 */
	static @Nullable BigDecimal alsSqlZahl(@Nullable String wert) {
		if (wert == null || !wert.matches("\\s*[+-]?\\s*(\\d+(\\.\\d*)?|\\.\\d+)([eE][+-]?\\d+)?\\s*")) {
			return null;
		}
		return new BigDecimal(wert.replaceAll("\\s", "").replace("+", ""));
	}

	/**
	 * {@code filter_var($wert, FILTER_VALIDATE_BOOLEAN, FILTER_NULL_ON_FAILURE)}:
	 * {@code true/1/on/yes} → true, {@code false/0/off/no/""} → false, sonst {@code null}.
	 */
	static @Nullable Boolean alsBool(@Nullable String wert) {
		if (wert == null) {
			return null;
		}
		return switch (wert.strip().toLowerCase(Locale.ROOT)) {
			case "1", "true", "on", "yes" -> Boolean.TRUE;
			case "0", "false", "off", "no", "" -> Boolean.FALSE;
			default -> null;
		};
	}
}
