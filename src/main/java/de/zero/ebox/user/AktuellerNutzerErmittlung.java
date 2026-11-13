package de.zero.ebox.user;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

import org.jspecify.annotations.Nullable;

/**
 * Ermittelt den {@link AktuellerNutzer} eines Requests aus Drupal-Session-Cookie und {@code token}
 * und merkt ihn sich am Request, damit pro Request nur einmal gesucht wird.
 *
 * <p>Genutzt vom Argument-Resolver (Controller-Parameter) und von der Legacy-Schicht, die – wie
 * tokenauth in Drupals {@code hook_init} – den Token für jeden Aufruf unter {@code js-api/*} prüft,
 * auch wenn der Endpunkt den Nutzer gar nicht braucht.
 */
public class AktuellerNutzerErmittlung {

	private static final String CACHE_ATTRIBUT = AktuellerNutzer.class.getName();

	private final NutzerErkennung nutzerErkennung;

	private final String sessionCookieName;

	AktuellerNutzerErmittlung(NutzerErkennung nutzerErkennung, String sessionCookieName) {
		this.nutzerErkennung = nutzerErkennung;
		this.sessionCookieName = sessionCookieName;
	}

	/** @throws UngueltigerTokenException wenn keine gültige Session besteht und der Token ungültig ist */
	public AktuellerNutzer ermittle(HttpServletRequest request) {
		if (request.getAttribute(CACHE_ATTRIBUT) instanceof AktuellerNutzer bekannt) {
			return bekannt;
		}
		AktuellerNutzer nutzer = nutzerErkennung.erkenne(sessionId(request), token(request));
		request.setAttribute(CACHE_ATTRIBUT, nutzer);
		return nutzer;
	}

	private @Nullable String sessionId(HttpServletRequest request) {
		Cookie[] cookies = request.getCookies();
		if (cookies == null) {
			return null;
		}
		for (Cookie cookie : cookies) {
			if (sessionCookieName.equals(cookie.getName())) {
				return cookie.getValue();
			}
		}
		return null;
	}

	/**
	 * Wie PHP {@code $_REQUEST['token']}: Query- oder Formular-Parameter; bei mehrfachem Vorkommen
	 * gewinnt wie in PHP der letzte Wert.
	 */
	private static @Nullable String token(HttpServletRequest request) {
		String[] werte = request.getParameterValues("token");
		return werte == null || werte.length == 0 ? null : werte[werte.length - 1];
	}
}
