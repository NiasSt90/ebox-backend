package de.zero.ebox.artist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import de.zero.ebox.FakeArtistQuellen;
import de.zero.ebox.artist.ArtistErkennung.Ergebnis;

/** Regeln der Erkennung (E6/21, Entscheidung 6): Fan-Schwelle 10, Stoppliste, Endungen, Einzelwörter nur exakt. */
class ArtistErkennungTest {

	static final FakeArtistQuellen QUELLEN = new FakeArtistQuellen();

	@AfterEach
	void zuruecksetzen() {
		QUELLEN.zuruecksetzen();
	}

	private static ArtistErkennung erkennung(boolean aktiv) {
		ArtistQuellenProperties properties = new Binder(new MapConfigurationPropertySource(Map.of(
				"ebox.artistquellen.aktiv", String.valueOf(aktiv), "ebox.artistquellen.deezer-url", QUELLEN.basis())))
				.bind("ebox.artistquellen", Bindable.of(ArtistQuellenProperties.class)).get();
		return new ArtistErkennung(properties, new Deezer(properties));
	}

	private static ArtistErkennung.Pruefung pruefe(String name) {
		return erkennung(true).pruefe(name);
	}

	@Test
	void bekannterArtistMitGenugFans() {
		QUELLEN.artist("Eelke Kleijn", 120_000);

		ArtistErkennung.Pruefung p = pruefe("Eelke Kleijn");

		assertThat(p.ergebnis()).isEqualTo(Ergebnis.GEFUNDEN);
		assertThat(p.name()).isEqualTo("eelke kleijn");
		assertThat(p.deezer().name()).isEqualTo("Eelke Kleijn");
	}

	@Test
	void fanSchwelle() {
		QUELLEN.artist("Kleiner Dj Name", 9);
		assertThat(pruefe("kleiner dj name").ergebnis()).isEqualTo(Ergebnis.NICHT_GEFUNDEN);
		QUELLEN.artist("Kleiner Dj Name", 10);
		assertThat(pruefe("kleiner dj name").ergebnis()).isEqualTo(Ergebnis.GEFUNDEN);
	}

	@Test
	void ohneEchtesBildNicht() {
		long id = QUELLEN.artist("Kein Bild Crew", 5000);
		QUELLEN.ohneBild(id);
		assertThat(pruefe("kein bild crew").ergebnis()).isEqualTo(Ergebnis.NICHT_GEFUNDEN);
	}

	@Test
	void stopplisteAuchMitVielenFans() {
		QUELLEN.artist("Radio", 4_000_000);
		QUELLEN.artist("Global Radio", 50_000);

		assertThat(pruefe("radio").ergebnis()).isEqualTo(Ergebnis.NICHT_GEFUNDEN);
		assertThat(pruefe("global radio").ergebnis()).as("nur Wörter der Stoppliste").isEqualTo(Ergebnis.NICHT_GEFUNDEN);
		assertThat(QUELLEN.anfragen("suche")).as("gar nicht erst gesucht").isZero();
	}

	@Test
	void endungenWerdenAbgeschnitten() {
		QUELLEN.artist("Reinier Zonneveld", 25_000);
		QUELLEN.artist("Matt Darey", 13_000);

		ArtistErkennung.Pruefung live = pruefe("Reinier Zonneveld Live");
		assertThat(live.ergebnis()).isEqualTo(Ergebnis.GEFUNDEN);
		assertThat(live.name()).isEqualTo("reinier zonneveld");
		assertThat(pruefe("matt darey presents").name()).isEqualTo("matt darey");
		assertThat(pruefe("matt darey (live)").name()).isEqualTo("matt darey");
	}

	@Test
	void einzelwortNurExakt() {
		QUELLEN.artist("Mangool", 3000);
		QUELLEN.artist("Joeski", 5000);

		assertThat(pruefe("mangool").ergebnis()).isEqualTo(Ergebnis.GEFUNDEN);
		assertThat(pruefe("joesk").ergebnis()).as("90 % ähnlich, aber nur ein Wort").isEqualTo(Ergebnis.NICHT_GEFUNDEN);
	}

	@Test
	void mehrereWorteAbSiebzigProzent() {
		QUELLEN.artist("Axwell", 9999);
		QUELLEN.artist("Chase and Statu", 300_000);

		assertThat(pruefe("axwell and ingrosso").ergebnis()).as("Teiltreffer, 48 % ähnlich").isEqualTo(Ergebnis.NICHT_GEFUNDEN);
		assertThat(pruefe("chase and status").ergebnis()).as("Tippvariante, 97 % ähnlich").isEqualTo(Ergebnis.GEFUNDEN);
	}

	@Test
	void deezerGestoertUndAbgeschaltet() {
		QUELLEN.deezerGestoert(true);
		assertThat(pruefe("eelke kleijn").ergebnis()).isEqualTo(Ergebnis.NICHT_ERREICHBAR);

		QUELLEN.deezerGestoert(false);
		QUELLEN.artist("Eelke Kleijn", 120_000);
		assertThat(erkennung(false).pruefe("eelke kleijn").ergebnis()).isEqualTo(Ergebnis.NICHT_GEFUNDEN);
	}

	@Test
	void aehnlichkeitWiePhpSimilarText() {
		assertThat(ArtistErkennung.aehnlichkeitProzent("world", "word")).isCloseTo(88.888, within(0.01));
	}
}
