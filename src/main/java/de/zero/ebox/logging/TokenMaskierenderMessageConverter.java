package de.zero.ebox.logging;

import java.util.Locale;
import java.util.regex.Pattern;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

/**
 * Ersetzt in Log-Meldungen den Wert des Legacy-Tokens durch {@code ***} (Auth-Strategie, T5: Tokens
 * nie im Klartext loggen). Ersetzt in {@code logback-spring.xml} die Konvertierungen {@code %m},
 * {@code %msg} und {@code %message}.
 *
 * <p>Abgedeckt sind URLs und Parameterlisten ({@code token=…}, z. B. DEBUG-Ausgaben des
 * DispatcherServlets) und SQL mit eingesetzten Bind-Werten ({@code "token" = '…'}, z. B. DEBUG des
 * jOOQ-LoggerListeners). Der eigene Code loggt Tokens ohnehin nicht; dies ist das Sicherheitsnetz.
 */
public class TokenMaskierenderMessageConverter extends MessageConverter {

	private static final Pattern PARAMETER = Pattern.compile("(?i)(\\btoken=)[^&\\s\"',;}\\]]+");

	private static final Pattern SQL_WERT = Pattern.compile("(?i)(\\btoken\"?\\s*=\\s*')(?:[^']|'')*'");

	@Override
	public String convert(ILoggingEvent event) {
		return maskiere(super.convert(event));
	}

	static String maskiere(String meldung) {
		// schneller Ausstieg für die allermeisten Meldungen
		if (meldung == null || !meldung.toLowerCase(Locale.ROOT).contains("token")) {
			return meldung;
		}
		String ergebnis = PARAMETER.matcher(meldung).replaceAll("$1***");
		return SQL_WERT.matcher(ergebnis).replaceAll("$1***'");
	}
}
