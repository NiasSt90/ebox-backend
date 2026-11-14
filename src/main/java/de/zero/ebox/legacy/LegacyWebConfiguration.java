package de.zero.ebox.legacy;

import java.io.IOException;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import de.zero.ebox.user.AktuellerNutzer;
import de.zero.ebox.user.AktuellerNutzerErmittlung;

/**
 * Querschnitt der Legacy-API (Vertrag, Abschnitt 2): CORS wie Apache, Token-Prüfung wie tokenauth
 * und {@link LegacyParameter} als Controller-Parameter.
 */
@Configuration(proxyBeanMethods = false)
class LegacyWebConfiguration implements WebMvcConfigurer {

	static final String PFAD_PRAEFIX = "/js-api/";

	private final AktuellerNutzerErmittlung nutzerErmittlung;

	/** Anonyme Aufrufe der Legacy-API erlaubt (Drupal-Verhalten); aus, sobald die Logs keine mehr zeigen. */
	private final boolean anonymLesen;

	LegacyWebConfiguration(AktuellerNutzerErmittlung nutzerErmittlung,
			@Value("${ebox.legacy.anonym-lesen:true}") boolean anonymLesen) {
		this.nutzerErmittlung = nutzerErmittlung;
		this.anonymLesen = anonymLesen;
	}

	/**
	 * tokenauth prüft in {@code hook_init} jeden Aufruf unter {@code js-api/*}: ein ungültiger Token
	 * bricht mit 403 ab, auch wenn der Endpunkt den Nutzer nicht braucht. Mit
	 * {@code ebox.legacy.anonym-lesen=false} bricht auch ein anonymer Aufruf mit 403 ab.
	 */
	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(new HandlerInterceptor() {
			@Override
			public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
				AktuellerNutzer nutzer = nutzerErmittlung.ermittle(request);
				if (!anonymLesen && nutzer.istAnonym() && !istLogin(request)) {
					// Auth-Strategie, Zugriff verschärfen: anonym nur noch, solange der Schalter es erlaubt
					throw new AnonymVerbotenException();
				}
				return true;
			}
		}).addPathPatterns(PFAD_PRAEFIX + "**");
	}

	/** Der Login ist der eine Aufruf, der anonym bleiben muss. */
	private static boolean istLogin(HttpServletRequest request) {
		String pfad = request.getRequestURI().substring(request.getContextPath().length());
		return pfad.equals(PFAD_PRAEFIX + "user/login") || pfad.equals(PFAD_PRAEFIX + "user/login.json");
	}

	@Override
	public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
		resolvers.add(new HandlerMethodArgumentResolver() {
			@Override
			public boolean supportsParameter(MethodParameter parameter) {
				return parameter.getParameterType() == LegacyParameter.class;
			}

			@Override
			public Object resolveArgument(MethodParameter parameter, @Nullable ModelAndViewContainer mavContainer,
					NativeWebRequest webRequest, @Nullable WebDataBinderFactory binderFactory) {
				HttpServletRequest request = webRequest.getNativeRequest(HttpServletRequest.class);
				return new LegacyParameter(PhpQueryString.parse(request.getQueryString()));
			}
		});
	}

	/**
	 * CORS wie im Apache von mischungxl ({@code 000-default.conf}): feste Header für alle Antworten,
	 * jeder {@code OPTIONS}-Request wird mit 200 beantwortet. Läuft vor Spring MVC, damit auch
	 * Fehlerantworten die Header tragen und Preflights nie einen Controller brauchen.
	 */
	@Bean
	FilterRegistrationBean<OncePerRequestFilter> legacyCorsFilter() {
		OncePerRequestFilter filter = new OncePerRequestFilter() {
			@Override
			protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
					throws ServletException, IOException {
				response.setHeader("Access-Control-Allow-Origin", "*");
				response.setHeader("Access-Control-Allow-Methods", "POST, GET, OPTIONS, DELETE, PUT");
				response.setHeader("Access-Control-Max-Age", "1000");
				response.setHeader("Access-Control-Allow-Headers", "Content-Type, origin, authorization, accept");
				if ("OPTIONS".equals(request.getMethod())) {
					response.setStatus(HttpServletResponse.SC_OK);
					return;
				}
				chain.doFilter(request, response);
			}
		};
		FilterRegistrationBean<OncePerRequestFilter> registrierung = new FilterRegistrationBean<>(filter);
		// Apache setzt die Header für alle Antworten, also auch für den Download (E2)
		registrierung.addUrlPatterns(PFAD_PRAEFIX + "*", "/mischungxl/download");
		return registrierung;
	}
}
