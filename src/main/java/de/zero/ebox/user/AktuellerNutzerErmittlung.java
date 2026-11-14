package de.zero.ebox.user;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

import org.jspecify.annotations.Nullable;

/**
 * Ermittelt den {@link AktuellerNutzer} eines Requests aus Keycloak-JWT ({@code Authorization: Bearer}),
 * Drupal-Session-Cookie und {@code token} und merkt ihn sich am Request, damit pro Request nur einmal
 * gesucht wird.
 *
 * <p>Genutzt vom Argument-Resolver (Controller-Parameter) und von der Legacy-Schicht, die – wie
 * tokenauth in Drupals {@code hook_init} – den Token für jeden Aufruf unter {@code js-api/*} prüft,
 * auch wenn der Endpunkt den Nutzer gar nicht braucht.
 */
public class AktuellerNutzerErmittlung {

	private static final String CACHE_ATTRIBUT = AktuellerNutzer.class.getName();

	private final NutzerErkennung nutzerErkennung;

	private static final String BEARER = "Bearer ";

	private final String sessionCookieName;

	private final KeycloakJwtPruefung jwtPruefung;

	AktuellerNutzerErmittlung(NutzerErkennung nutzerErkennung, String sessionCookieName, KeycloakJwtPruefung jwtPruefung) {
		this.nutzerErkennung = nutzerErkennung;
		this.sessionCookieName = sessionCookieName;
		this.jwtPruefung = jwtPruefung;
	}

	/**
	 * @throws UngueltigesJwtException wenn ein Bearer-Token mitkommt, das nicht gültig ist
	 * @throws UngueltigerTokenException wenn keine gültige Session besteht und der Token ungültig ist
	 */
	public AktuellerNutzer ermittle(HttpServletRequest request) {
		if (request.getAttribute(CACHE_ATTRIBUT) instanceof AktuellerNutzer bekannt) {
			return bekannt;
		}
		String bearer = bearer(request);
		AktuellerNutzer nutzer = bearer != null && jwtPruefung.aktiv()
				? nutzerErkennung.ausJwt(jwtPruefung.pruefe(bearer))
				: nutzerErkennung.erkenne(sessionId(request), token(request));
		request.setAttribute(CACHE_ATTRIBUT, nutzer);
		return nutzer;
	}

	/** Session-ID aus dem Drupal-Cookie, falls mitgeschickt (für {@code sessid} in {@code connect}). */
	public @Nullable String sessionIdAusCookie(HttpServletRequest request) {
		return sessionId(request);
	}

	private static @Nullable String bearer(HttpServletRequest request) {
		String header = request.getHeader("Authorization");
		if (header == null || !header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
			return null;
		}
		String token = header.substring(BEARER.length()).strip();
		return token.isEmpty() ? null : token;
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
