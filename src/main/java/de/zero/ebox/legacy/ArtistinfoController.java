package de.zero.ebox.legacy;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import de.zero.ebox.artist.ArtistLeser;
import de.zero.ebox.artist.ArtistLeser.ArtistDetails;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code POST js-api/mischungxl/artistinfo?id=<djid>} bzw. {@code ?nid=<artistnid>} (Vertrag 4.10):
 * {@code MxlArtistNode}. Genau eine der beiden IDs muss größer 0 sein, sonst {@code [null]}; eine
 * unbekannte ID ergibt ein Objekt aus null-Feldern.
 */
@RestController
class ArtistinfoController {

	private final ArtistLeser artists;

	private final JsonMapper mapper;

	ArtistinfoController(ArtistLeser artists, JsonMapper mapper) {
		this.artists = artists;
		this.mapper = mapper;
	}

	@PostMapping(path = { "/js-api/mischungxl/artistinfo", "/js-api/mischungxl/artistinfo.json" },
			produces = MediaType.APPLICATION_JSON_VALUE)
	Object artistinfo(LegacyParameter parameter) {
		long djid = Php.alsInt(parameter.roh("id"));
		long artistnid = Php.alsInt(parameter.roh("nid"));
		Optional<ArtistDetails> artist;
		if (djid > 0 && artistnid == 0) {
			List<Integer> nids = djid > Integer.MAX_VALUE ? List.of() : artists.nidsZuDjid((int) djid);
			artist = nids.isEmpty() ? Optional.empty() : artists.lade(nids.getFirst());
		}
		else if (djid == 0 && artistnid > 0) {
			artist = artistnid > Integer.MAX_VALUE ? Optional.empty() : artists.lade((int) artistnid);
		}
		else {
			return Collections.singletonList(null);
		}
		return abbilden(artist.orElse(null));
	}

	/** Felder in der Reihenfolge der PHP-Klasse; {@code taxonomy} und {@code similar_artists} nur, wenn gesetzt. */
	private Map<String, @Nullable Object> abbilden(@Nullable ArtistDetails a) {
		Map<String, @Nullable Object> m = new LinkedHashMap<>();
		m.put("id", a == null ? null : a.djid());
		m.put("name", a == null ? null : a.titel());
		m.put("country", a == null ? null : a.land());
		m.put("lastfm_artistinfo_timestamp", a == null ? null : a.lastfmZeitstempel());
		m.put("lastfm_artistinfo", a == null ? null : lastfmInfo(a.lastfmInfo()));
		m.put("modified", a == null ? null : a.lastfmZeitstempel());
		m.put("nid", a == null ? null : a.nid());
		m.put("biography", null);
		m.put("imageurl", null);
		if (a != null) {
			m.put("taxonomy", taxonomie(a));
			if (a.istArtist()) {
				m.put("similar_artists", a.aehnliche().stream().map(s -> {
					Map<String, Object> e = new LinkedHashMap<>();
					e.put("match", s.uebereinstimmung());
					e.put("nid", s.nid());
					return e;
				}).toList());
			}
		}
		return m;
	}

	/** {@code json_decode()}: ungültiges oder leeres JSON wird {@code null}. */
	private @Nullable Object lastfmInfo(@Nullable String json) {
		if (json == null || json.isBlank()) {
			return null;
		}
		try {
			return mapper.readTree(json);
		}
		catch (JacksonException e) {
			return null;
		}
	}

	private static Object taxonomie(ArtistDetails a) {
		if (a.begriffe().isEmpty()) {
			return List.of();
		}
		Map<String, Object> m = new LinkedHashMap<>();
		for (ArtistLeser.Begriff b : a.begriffe()) {
			Map<String, @Nullable Object> t = new LinkedHashMap<>();
			t.put("tid", b.tid());
			t.put("vid", b.vid());
			t.put("name", b.name());
			t.put("description", b.beschreibung());
			t.put("weight", b.gewicht());
			t.put("v_weight_unused", b.vokabularGewicht());
			m.put(Integer.toString(b.tid()), t);
		}
		return m;
	}
}
