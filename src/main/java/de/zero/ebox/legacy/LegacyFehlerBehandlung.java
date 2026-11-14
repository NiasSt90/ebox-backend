package de.zero.ebox.legacy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import de.zero.ebox.user.KeycloakNichtErreichbarException;
import de.zero.ebox.user.UngueltigerTokenException;
import de.zero.ebox.user.UngueltigesJwtException;

/**
 * Fehlerantworten wie Drupals Services-Server (Vertrag, Abschnitt 2.3). Verglichen wird laut
 * Messlatte nur der Statuscode; die Bodies folgen trotzdem dem Original, soweit es günstig ist.
 */
@RestControllerAdvice(basePackageClasses = LegacyFehlerBehandlung.class)
class LegacyFehlerBehandlung {

	private static final Logger log = LoggerFactory.getLogger(LegacyFehlerBehandlung.class);

	/** Pflichtargument fehlt: 401 mit leerem Body. */
	@ExceptionHandler(FehlendesArgumentException.class)
	ResponseEntity<Void> fehlendesArgument(FehlendesArgumentException e) {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
	}

	/** Anonymer Schreibzugriff (behoben, Drupal schrieb unter uid 0): 403 mit leerem Body. */
	@ExceptionHandler(AnonymVerbotenException.class)
	ResponseEntity<Void> anonym(AnonymVerbotenException e) {
		return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
	}

	/** Bearer-Token ungültig (gibt es bei Drupal nicht): 401 wie bei OAuth2-Ressourcenservern. */
	@ExceptionHandler(UngueltigesJwtException.class)
	ResponseEntity<Void> ungueltigesJwt(UngueltigesJwtException e) {
		log.info("{}", e.getMessage());
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED).header(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"invalid_token\"")
				.build();
	}

	/** Keycloak nicht erreichbar oder falsch angebunden: Login nicht prüfbar. */
	@ExceptionHandler(KeycloakNichtErreichbarException.class)
	ResponseEntity<Object[]> keycloakFehlt(KeycloakNichtErreichbarException e) {
		log.error("Login nicht möglich: {}", e.getMessage(), e.getCause());
		return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new Object[] { null });
	}

	/** tokenauth: {@code drupal_access_denied()} – 403 mit HTML-Seite. */
	@ExceptionHandler(UngueltigerTokenException.class)
	ResponseEntity<String> ungueltigerToken(UngueltigerTokenException e) {
		return ResponseEntity.status(HttpStatus.FORBIDDEN).contentType(MediaType.TEXT_HTML)
				.body("<html><body><h1>Zugriff verweigert</h1></body></html>");
	}

	/**
	 * Exception im Callback: 500 mit leerem Body. Fehler von Spring MVC selbst (falsche Methode,
	 * nicht lesbarer Body …) behalten ihren Status.
	 */
	@ExceptionHandler(Exception.class)
	ResponseEntity<Void> fehler(Exception e) {
		if (e instanceof ErrorResponse springFehler) {
			return ResponseEntity.status(springFehler.getStatusCode()).build();
		}
		if (e instanceof IllegalArgumentException) {
			// ungültige Eingabe des Clients (Drupal: PHP-TypeError) – kein Fehler von ebox-backend
			log.warn("Ungültige Eingabe in der Legacy-API: {}", e.getMessage());
		}
		else {
			log.error("Fehler in der Legacy-API", e);
		}
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
	}
}
