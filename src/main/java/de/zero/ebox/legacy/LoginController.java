package de.zero.ebox.legacy;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import de.zero.ebox.user.AktuellerNutzer;
import de.zero.ebox.user.DrupalProperties;
import de.zero.ebox.user.DrupalSessions;
import de.zero.ebox.user.KeycloakLogin;
import de.zero.ebox.user.NutzerErkennung;
import de.zero.ebox.user.UngueltigesJwtException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code POST js-api/user/login} (Vertrag 4.1) mit Keycloak statt {@code users.pass} (Auth-Strategie, Etappe 3):
 * Passwort per Direct Grant prüfen, dann wie Drupal eine Session anlegen und das Cookie setzen. Android, rssdl und
 * Kodi merken davon nichts.
 */
@RestController
class LoginController {

	private static final Logger log = LoggerFactory.getLogger(LoginController.class);

	private final KeycloakLogin keycloak;

	private final NutzerErkennung erkennung;

	private final DrupalSessions sessions;

	private final DrupalNutzerobjekt nutzerobjekt;

	private final DrupalProperties drupal;

	private final JsonMapper mapper;

	LoginController(KeycloakLogin keycloak, NutzerErkennung erkennung, DrupalSessions sessions,
			DrupalNutzerobjekt nutzerobjekt, DrupalProperties drupal, JsonMapper mapper) {
		this.keycloak = keycloak;
		this.erkennung = erkennung;
		this.sessions = sessions;
		this.nutzerobjekt = nutzerobjekt;
		this.drupal = drupal;
		this.mapper = mapper;
	}

	@PostMapping(path = { "/js-api/user/login", "/js-api/user/login.json" }, produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<?> login(AktuellerNutzer aufrufer, @RequestBody(required = false) @Nullable String body,
			@RequestHeader(value = HttpHeaders.CONTENT_TYPE, required = false) @Nullable String contentType,
			HttpServletRequest request) {
		if (!aufrufer.istAnonym()) {
			// services_error('Already logged in as …', 406)
			return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE).body(new Object[] { null });
		}
		Map<String, @Nullable String> felder = felder(body, contentType, request);
		String name = felder.get("username");
		String passwort = felder.get("password");
		if (name == null) {
			throw new FehlendesArgumentException("username");
		}
		if (passwort == null) {
			throw new FehlendesArgumentException("password");
		}
		Optional<AktuellerNutzer> nutzer = name.isEmpty() || passwort.isEmpty() ? Optional.empty()
				: keycloak.anmelden(name, passwort).flatMap(this::drupalNutzer);
		if (nutzer.isEmpty()) {
			// services_error('Wrong username or password.', 401) – Body [null]
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new Object[] { null });
		}
		int uid = nutzer.get().uid();
		String sid = sessions.anlegen(uid, nutzer.get().rollen());
		Map<String, Object> antwort = new LinkedHashMap<>();
		antwort.put("sessid", sid);
		antwort.put("session_name", drupal.effektiverSessionCookieName());
		antwort.put("user", nutzerobjekt.laden(uid));
		return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, sessions.cookie(sid).toString()).body(antwort);
	}

	private Optional<AktuellerNutzer> drupalNutzer(Jwt jwt) {
		try {
			return Optional.of(erkennung.ausJwt(jwt));
		}
		catch (UngueltigesJwtException e) {
			// Keycloak kennt das Passwort, aber ohne uid bzw. aktives Drupal-Konto gibt es keine Session
			log.warn("Login ohne passendes Drupal-Konto (Keycloak-Nutzer {}): {}", jwt.getSubject(), e.getMessage());
			return Optional.empty();
		}
	}

	/** {@code source: data}: JSON-Objekt oder form-urlencoded (auch ohne Content-Type). */
	private Map<String, @Nullable String> felder(@Nullable String body, @Nullable String contentType,
			HttpServletRequest request) {
		Map<String, @Nullable String> felder = new LinkedHashMap<>();
		if (contentType != null && contentType.toLowerCase().startsWith("application/json")) {
			try {
				JsonNode wurzel = body == null || body.isBlank() ? null : mapper.readTree(body);
				if (wurzel != null && wurzel.isObject()) {
					for (String feld : new String[] { "username", "password" }) {
						JsonNode wert = wurzel.get(feld);
						felder.put(feld, wert == null || wert.isNull() || wert.isContainer() ? null : wert.asString());
					}
				}
			}
			catch (JacksonException e) {
				// json_decode() → NULL: beide Argumente fehlen
			}
			return felder;
		}
		PhpQueryString formular = LegacyBody.formular(body, contentType, request);
		felder.put("username", formular.skalar("username"));
		felder.put("password", formular.skalar("password"));
		return felder;
	}
}
