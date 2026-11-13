package de.zero.ebox.user;

import jakarta.servlet.http.HttpServletRequest;

import org.jspecify.annotations.Nullable;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Stellt {@link AktuellerNutzer} als Controller-Parameter bereit.
 *
 * <p>Bewusst ohne Spring Security und ohne Servlet-Filter: In Etappe 1 wird nur erkannt, nicht
 * autorisiert. Der Resolver greift nur bei Handlern, die den Nutzer verlangen – Health-Checks u. ä.
 * lösen also keine DB-Abfrage aus, und {@code ?token=} wird nur dort ausgewertet, wo ein Endpunkt
 * es vorsieht (entspricht der Pfad-Whitelist {@code tokenauth_pages} in Drupal). Spring Security
 * kommt erst mit JWT (Etappe 3) ins Spiel.
 *
 * <p>Wirft {@link UngueltigerTokenException}; die Antwort darauf bestimmt der aufrufende Controller
 * bzw. die Adapter-Schicht der Legacy-API.
 */
class AktuellerNutzerArgumentResolver implements HandlerMethodArgumentResolver {

	private final AktuellerNutzerErmittlung ermittlung;

	AktuellerNutzerArgumentResolver(AktuellerNutzerErmittlung ermittlung) {
		this.ermittlung = ermittlung;
	}

	@Override
	public boolean supportsParameter(MethodParameter parameter) {
		return parameter.getParameterType() == AktuellerNutzer.class;
	}

	@Override
	public AktuellerNutzer resolveArgument(MethodParameter parameter, @Nullable ModelAndViewContainer mavContainer,
			NativeWebRequest webRequest, @Nullable WebDataBinderFactory binderFactory) {
		return ermittlung.ermittle(webRequest.getNativeRequest(HttpServletRequest.class));
	}
}
