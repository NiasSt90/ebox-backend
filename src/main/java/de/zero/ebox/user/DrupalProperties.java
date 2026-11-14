package de.zero.ebox.user;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Angaben zur Drupal-Installation, deren Sessions ebox-backend mitliest ({@code ebox.drupal.*}).
 *
 * @param baseUrl {@code $base_url} von Drupal, also der Wert von {@code WEB_URL} im Compose-Projekt
 *        (live {@code https://www.dj-junkies.de}, test {@code https://test.dj-junkies.de}, lokal
 *        {@code http://localhost:8080})
 * @param cookieDomain {@code $cookie_domain} aus Drupals {@code settings.php}; dort heute
 *        auskommentiert, daher leer lassen
 * @param sessionCookieName fester Cookie-Name; überschreibt die Ableitung (nur für Sonderfälle)
 */
@ConfigurationProperties("ebox.drupal")
public record DrupalProperties(String baseUrl, @Nullable String cookieDomain, @Nullable String sessionCookieName) {

	/**
	 * Name des Drupal-Session-Cookies, gebildet wie in Drupal 6 {@code conf_init()}
	 * ({@code includes/bootstrap.inc}, Ende der Funktion):
	 * <pre>
	 * if ($cookie_domain) $session_name = $cookie_domain;
	 * else list( , $session_name) = explode('://', $base_url, 2);
	 * if (ini_get('session.cookie_secure')) $session_name .= 'SSL';
	 * session_name('SESS'. md5($session_name));
	 * </pre>
	 * {@code session.cookie_secure} ist in mischungxl nicht gesetzt, der Zusatz {@code SSL} entfällt.
	 * Beispiel: {@code https://www.dj-junkies.de} → {@code SESSae12b7521cd9b8c8902e1282185d1b67}.
	 */
	public String effektiverSessionCookieName() {
		if (sessionCookieName != null && !sessionCookieName.isBlank()) {
			return sessionCookieName;
		}
		return "SESS" + md5Hex(sessionName());
	}

	/**
	 * Domain des Session-Cookies wie {@code session.cookie_domain} aus {@code conf_init()}: {@code $cookie_domain}
	 * bzw. der Host ohne führende Punkte, {@code www.} und Port; gesetzt nur, wenn er mindestens zwei Punkte hat
	 * und keine IP ist. Drupal nimmt den Host des Requests, hier steht dafür der Host von {@link #baseUrl()}
	 * (nginx leitet nur diesen Host weiter). Ohne führenden Punkt (RFC 6265, gleiche Wirkung).
	 * Beispiel: {@code https://www.dj-junkies.de} → {@code dj-junkies.de}; {@code http://localhost:8080} → keine.
	 */
	public @Nullable String sessionCookieDomain() {
		String domain;
		if (cookieDomain != null && !cookieDomain.isEmpty()) {
			domain = cookieDomain;
		}
		else {
			String host = sessionName();
			int pfad = host.indexOf('/');
			host = pfad < 0 ? host : host.substring(0, pfad);
			while (host.startsWith(".")) {
				host = host.substring(1);
			}
			if (host.startsWith("www.")) {
				host = host.substring(4);
			}
			int port = host.indexOf(':');
			domain = "." + (port < 0 ? host : host.substring(0, port));
		}
		boolean genugPunkte = domain.split("\\.", -1).length > 2;
		boolean ip = domain.replace(".", "").chars().allMatch(Character::isDigit);
		if (!genugPunkte || ip) {
			return null;
		}
		return domain.startsWith(".") ? domain.substring(1) : domain;
	}

	/** Drupal läuft über https; das Session-Cookie bekommt dann {@code Secure}. */
	public boolean https() {
		return baseUrl != null && baseUrl.startsWith("https://");
	}

	private String sessionName() {
		if (cookieDomain != null && !cookieDomain.isEmpty()) {
			return cookieDomain;
		}
		if (baseUrl == null || baseUrl.isBlank()) {
			throw new IllegalStateException("ebox.drupal.base-url fehlt (Drupal-$base_url, z. B. https://www.dj-junkies.de)");
		}
		int schemaEnde = baseUrl.indexOf("://");
		// wie PHP explode('://', …, 2)[1]: alles hinter dem Schema, inklusive Port und Pfad
		return schemaEnde < 0 ? "" : baseUrl.substring(schemaEnde + 3);
	}

	private static String md5Hex(String value) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(value.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
