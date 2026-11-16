package de.zero.ebox.node;

import java.nio.charset.StandardCharsets;

/**
 * PHP-Stringfunktionen und {@code preg_*} ohne {@code /u} arbeiten auf Bytes. Für einen genauen Nachbau wird der Text
 * als Folge von Bytes (UTF-8 → ISO-8859-1, ein Zeichen je Byte) verarbeitet und danach zurückgewandelt; Javas
 * {@code CASE_INSENSITIVE} und {@code \w} gelten dann wie bei PHP nur für ASCII.
 */
public final class PhpText {

	private PhpText() {
	}

	public static String alsBytes(String text) {
		return new String(text.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
	}

	public static String ausBytes(String bytes) {
		return new String(bytes.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
	}

	/** {@code strtolower} (PHP ≥ 8.2: nur ASCII). */
	public static String klein(String text) {
		StringBuilder s = new StringBuilder(text.length());
		text.chars().forEach(c -> s.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : (char) c));
		return s.toString();
	}

	/** {@code trim($text, $zeichen)} für eine Liste einzelner (ASCII-)Zeichen. */
	public static String trim(String text, String zeichen) {
		int von = 0;
		int bis = text.length();
		while (von < bis && zeichen.indexOf(text.charAt(von)) >= 0) {
			von++;
		}
		while (bis > von && zeichen.indexOf(text.charAt(bis - 1)) >= 0) {
			bis--;
		}
		return text.substring(von, bis);
	}

	/** {@code trim()} ohne Zeichenliste: Leerzeichen, \t, \n, \r, \0, \x0B. */
	public static String trim(String text) {
		return trim(text, " \t\n\r\0\u000B");
	}

	/** Länge in Bytes ({@code strlen}). */
	public static int strlen(String text) {
		return text.getBytes(StandardCharsets.UTF_8).length;
	}
}
