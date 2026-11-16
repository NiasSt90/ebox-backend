package de.zero.ebox.user;

import java.util.List;

import org.jooq.DSLContext;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Stellt {@link AktuellerNutzerErmittlung} mit dem Session-Cookie-Namen der Umgebung bereit und registriert den Argument-Resolver. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ DrupalProperties.class, KeycloakProperties.class })
class NutzerWebConfiguration {

	@Bean
	KeycloakJwtPruefung keycloakJwtPruefung(KeycloakProperties keycloak) {
		return new KeycloakJwtPruefung(keycloak);
	}

	@Bean
	KeycloakLogin keycloakLogin(KeycloakProperties keycloak, KeycloakJwtPruefung pruefung, DSLContext dsl) {
		return new KeycloakLogin(keycloak, pruefung, new DrupalPasswortUebernahme(keycloak, dsl));
	}

	@Bean
	AktuellerNutzerErmittlung aktuellerNutzerErmittlung(NutzerErkennung nutzerErkennung, DrupalProperties drupal,
			KeycloakJwtPruefung jwtPruefung) {
		// beim Start auswerten, damit eine fehlende base-url sofort auffällt
		return new AktuellerNutzerErmittlung(nutzerErkennung, drupal.effektiverSessionCookieName(), jwtPruefung);
	}

	@Bean
	WebMvcConfigurer aktuellerNutzerArgumentResolverKonfiguration(AktuellerNutzerErmittlung ermittlung) {
		return new WebMvcConfigurer() {
			@Override
			public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
				resolvers.add(new AktuellerNutzerArgumentResolver(ermittlung));
			}
		};
	}
}
