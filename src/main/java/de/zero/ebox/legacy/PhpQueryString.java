package de.zero.ebox.legacy;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * Query-String so zerlegt, wie PHP {@code $_GET} befüllt.
 *
 * <p>Drupals Services-Server liest skalare Parameter ausschließlich aus {@code $_GET}, auch bei POST
 * (Vertrag der Legacy-API, Abschnitt 2.2). Servlet-{@code getParameter()} mischt dagegen
 * Formular-Bodies hinein und kennt die PHP-Array-Notation nicht. Abgebildet wird:
 * <ul>
 * <li>{@code a=1&a=2}: der letzte Wert gewinnt</li>
 * <li>{@code a[]=1&a[]=2} bzw. {@code a[x]=1}: Liste in Reihenfolge des Auftretens</li>
 * <li>{@code +} ist ein Leerzeichen; {@code .} und Leerzeichen im Namen werden zu {@code _}</li>
 * </ul>
 * Ein späteres Skalar überschreibt eine Liste und umgekehrt, wie in PHP.
 */
final class PhpQueryString {

	private final Map<String, Wert> werte;

	private PhpQueryString(Map<String, Wert> werte) {
		this.werte = werte;
	}

	static PhpQueryString parse(@Nullable String queryString) {
		Map<String, Wert> werte = new LinkedHashMap<>();
		if (queryString == null || queryString.isEmpty()) {
			return new PhpQueryString(werte);
		}
		for (String paar : queryString.split("&")) {
			if (paar.isEmpty()) {
				continue;
			}
			int gleich = paar.indexOf('=');
			String rohName = dekodiere(gleich < 0 ? paar : paar.substring(0, gleich));
			String wert = gleich < 0 ? "" : dekodiere(paar.substring(gleich + 1));
			int klammer = rohName.indexOf('[');
			if (klammer > 0 && rohName.indexOf(']', klammer) > klammer) {
				String name = normalisiereName(rohName.substring(0, klammer));
				Wert bisher = werte.get(name);
				Liste liste = bisher instanceof Liste l ? l : new Liste(new ArrayList<>());
				liste.werte().add(wert);
				werte.put(name, liste);
			}
			else if (!rohName.isEmpty()) {
				werte.put(normalisiereName(rohName), new Skalar(wert));
			}
		}
		return new PhpQueryString(werte);
	}

	/** Skalarer Wert; {@code null}, wenn der Parameter fehlt oder eine Liste ist (PHP: Array statt String). */
	@Nullable String skalar(String name) {
		return werte.get(name) instanceof Skalar s ? s.wert() : null;
	}

	/** Namen in Reihenfolge des ersten Auftretens. */
	List<String> namen() {
		return List.copyOf(werte.keySet());
	}

	/** Ob der Parameter überhaupt vorkommt ({@code isset($_GET[name])}), auch leer oder als Liste. */
	boolean vorhanden(String name) {
		return werte.containsKey(name);
	}

	/**
	 * Werte als Liste: {@code a[]=…} ergibt alle Elemente, ein Skalar {@code a=5} ein Element
	 * (Services castet {@code type: array} so), fehlend eine leere Liste.
	 */
	List<String> liste(String name) {
		Wert wert = werte.get(name);
		if (wert instanceof Liste l) {
			return Collections.unmodifiableList(l.werte());
		}
		if (wert instanceof Skalar s) {
			return List.of(s.wert());
		}
		return List.of();
	}

	private static String dekodiere(String text) {
		try {
			return URLDecoder.decode(text, StandardCharsets.UTF_8);
		}
		catch (IllegalArgumentException e) {
			// PHP dekodiert ungültige %-Folgen nicht, sondern lässt sie stehen
			return text.replace('+', ' ');
		}
	}

	private static String normalisiereName(String name) {
		return name.replace('.', '_').replace(' ', '_');
	}

	private sealed interface Wert permits Skalar, Liste {
	}

	private record Skalar(String wert) implements Wert {
	}

	private record Liste(List<String> werte) implements Wert {
	}
}
