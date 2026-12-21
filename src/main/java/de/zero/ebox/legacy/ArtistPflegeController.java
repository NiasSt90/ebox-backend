package de.zero.ebox.legacy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import de.zero.ebox.artist.ArtistPflege;
import de.zero.ebox.artist.ArtistPflege.Aenderung;
import de.zero.ebox.artist.ArtistPflege.UngueltigException;
import de.zero.ebox.user.AktuellerNutzer;
import de.zero.ebox.user.Rolle;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Artist-Pflege (E6/13, S6b): {@code artist} (lesen) und {@code artistbearbeiten} nur für Admins,
 * {@code artistanlegen} auch für Uploader. Antwort jeweils {@code {nid, name, aliases, country, artisttype,
 * lastfm_artistname, lastfm_nexttry, lastfm_errorcount, djid, genres: [tid], similar_artists: [{nid, name, match}]}};
 * Fehler wie bei der Set-Pflege.
 */
@RestController
class ArtistPflegeController {

	private final ArtistPflege pflege;

	private final JsonMapper mapper;

	ArtistPflegeController(ArtistPflege pflege, JsonMapper mapper) {
		this.pflege = pflege;
		this.mapper = mapper;
	}

	@GetMapping(path = { "/js-api/mischungxl/artist", "/js-api/mischungxl/artist.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Object> lesen(LegacyParameter parameter, AktuellerNutzer nutzer) {
		int nid = (int) Php.alsInt(parameter.pflicht("nid"));
		AnonymVerbotenException.pruefe(nutzer);
		if (!nutzer.rollen().contains(Rolle.ADMIN)) {
			return verboten();
		}
		return antwort(nid);
	}

	/** {@code POST js-api/mischungxl/artistanlegen}, Body {@code {name}}. */
	@PostMapping(path = { "/js-api/mischungxl/artistanlegen", "/js-api/mischungxl/artistanlegen.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Object> anlegen(AktuellerNutzer nutzer, @RequestBody(required = false) @Nullable String body) {
		AnonymVerbotenException.pruefe(nutzer);
		if (!nutzer.rollen().contains(Rolle.ADMIN) && !nutzer.rollen().contains(Rolle.UPLOADER)) {
			return verboten();
		}
		try {
			return antwort(pflege.anlegen(json(body).path("name").asString(""), nutzer.uid()));
		}
		catch (UngueltigException e) {
			return formFehler(e);
		}
	}

	/**
	 * {@code POST js-api/mischungxl/artistbearbeiten?nid=}, Body {@code {name?, aliases?: [], artisttype?: normal|blacklisted,
	 * country?, lastfm_artistname?, genres?: [tid], abgleich?: true}}.
	 */
	@PostMapping(path = { "/js-api/mischungxl/artistbearbeiten", "/js-api/mischungxl/artistbearbeiten.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Object> bearbeiten(LegacyParameter parameter, AktuellerNutzer nutzer,
			@RequestBody(required = false) @Nullable String body) {
		int nid = (int) Php.alsInt(parameter.pflicht("nid"));
		AnonymVerbotenException.pruefe(nutzer);
		if (!nutzer.rollen().contains(Rolle.ADMIN)) {
			return verboten();
		}
		JsonNode n = json(body);
		List<String> aliases = null;
		if (n.has("aliases")) {
			aliases = new ArrayList<>();
			for (JsonNode a : n.path("aliases")) {
				aliases.add(a.asString(""));
			}
		}
		List<Integer> genres = null;
		if (n.has("genres")) {
			genres = new ArrayList<>();
			for (JsonNode g : n.path("genres")) {
				genres.add(g.asInt(0));
			}
		}
		try {
			boolean gefunden = pflege.bearbeiten(nid, new Aenderung(text(n, "name"), aliases, text(n, "artisttype"),
					text(n, "country"), text(n, "lastfm_artistname"), genres, n.path("abgleich").asBoolean(false)));
			return gefunden ? antwort(nid) : ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Object[] { null });
		}
		catch (UngueltigException e) {
			return formFehler(e);
		}
	}

	private ResponseEntity<Object> antwort(int nid) {
		return pflege.laden(nid).<ResponseEntity<Object>>map(ResponseEntity::ok)
				.orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).body(new Object[] { null }));
	}

	private static @Nullable String text(JsonNode n, String feld) {
		return n.has(feld) && !n.path(feld).isNull() ? n.path(feld).asString("") : null;
	}

	private JsonNode json(@Nullable String body) {
		return body == null || body.isBlank() ? mapper.createObjectNode() : mapper.readTree(body);
	}

	private static ResponseEntity<Object> verboten() {
		return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new Object[] { null });
	}

	private static ResponseEntity<Object> formFehler(UngueltigException e) {
		return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE).body(Map.of("form_errors", Map.of(e.feld(), e.getMessage())));
	}
}
