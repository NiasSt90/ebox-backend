package de.zero.ebox.user;

import java.util.List;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Registriert {@link AktuellerNutzerArgumentResolver} mit dem Session-Cookie-Namen der Umgebung. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(DrupalProperties.class)
class NutzerWebConfiguration implements WebMvcConfigurer {

	private final NutzerErkennung nutzerErkennung;

	private final String sessionCookieName;

	NutzerWebConfiguration(NutzerErkennung nutzerErkennung, DrupalProperties drupal) {
		this.nutzerErkennung = nutzerErkennung;
		// beim Start auswerten, damit eine fehlende base-url sofort auffällt
		this.sessionCookieName = drupal.effektiverSessionCookieName();
	}

	@Override
	public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
		resolvers.add(new AktuellerNutzerArgumentResolver(nutzerErkennung, sessionCookieName));
	}
}
