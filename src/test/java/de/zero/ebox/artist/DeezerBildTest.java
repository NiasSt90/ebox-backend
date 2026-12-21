package de.zero.ebox.artist;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import de.zero.ebox.FakeArtistQuellen;
import tools.jackson.databind.json.JsonMapper;

/** Echtes Bild bei Deezer (E6/21): Platzhalter, leere Antwort und die Kennung ohne Bild zählen nicht. */
class DeezerBildTest {

	static final FakeArtistQuellen QUELLEN = new FakeArtistQuellen();

	final Deezer deezer = new Deezer(new Binder(new MapConfigurationPropertySource(Map.of("ebox.artistquellen.deezer-url",
			QUELLEN.basis()))).bind("ebox.artistquellen", Bindable.of(ArtistQuellenProperties.class)).get());

	@AfterEach
	void zuruecksetzen() {
		QUELLEN.zuruecksetzen();
	}

	private static Deezer.Artist mitBild(String url) {
		return new Deezer.Artist(1, "x", 100, JsonMapper.builder().build().createObjectNode().put("picture_small", url));
	}

	@Test
	void echtesBildUndLeeresBild() {
		assertThat(deezer.hatBild(mitBild(QUELLEN.basis() + "/images/artist/abc1/56x56-000000-80-0-0.jpg"))).isTrue();
		QUELLEN.ohneBild(1);
		assertThat(deezer.hatBild(mitBild(QUELLEN.basis() + "/images/artist/abc1/56x56-000000-80-0-0.jpg"))).isFalse();
	}

	@Test
	void ohneBildKennungUndKeineUrl() {
		assertThat(deezer.hatBild(mitBild(QUELLEN.basis() + "/images/artist/d41d8cd98f00b204e9800998ecf8427e/56x56-000000-80-0-0.jpg")))
				.isFalse();
		assertThat(deezer.hatBild(mitBild(QUELLEN.basis() + "/images/artist//56x56-000000-80-0-0.jpg"))).isFalse();
		assertThat(deezer.hatBild(mitBild(""))).isFalse();
	}

	@Test
	void platzhalter() {
		assertThat(Deezer.istPlatzhalter(new byte[0])).isTrue();
		assertThat(Deezer.istPlatzhalter("ein Bild".getBytes(StandardCharsets.UTF_8))).isFalse();
	}
}
