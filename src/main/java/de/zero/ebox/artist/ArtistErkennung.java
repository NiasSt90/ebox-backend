package de.zero.ebox.artist;

import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import de.zero.ebox.node.PhpText;

/**
 * Gibt es einen Namen aus einem Set-Titel als Artist? Statt Last.fm über die Deezer-Suche (E6/21, Messung auf dem
 * Prod-Dump): Namensähnlichkeit > 70 % ({@code similar_text}), mindestens {@code fan-schwelle} Fans, ein echtes Bild bei
 * Deezer, Einzelwörter nur bei exakt gleichem Namen; Namen der Stoppliste nie, Endungen wie „live“ oder „presents“ vorher
 * abgeschnitten.
 */
@Component
@EnableConfigurationProperties(ArtistQuellenProperties.class)
public class ArtistErkennung {

	/** Ergebnis der Prüfung. */
	public enum Ergebnis {
		GEFUNDEN, NICHT_GEFUNDEN,
		/** Deezer nicht erreichbar oder Quota: später noch einmal versuchen */
		NICHT_ERREICHBAR
	}

	/**
	 * @param name anzulegender Name (klein, ohne abgeschnittene Endung); nur bei {@link Ergebnis#GEFUNDEN}
	 * @param deezer der passende Deezer-Artist; nur bei {@link Ergebnis#GEFUNDEN}
	 */
	public record Pruefung(Ergebnis ergebnis, String name, Deezer.@Nullable Artist deezer) {

		static final Pruefung NICHT_GEFUNDEN = new Pruefung(Ergebnis.NICHT_GEFUNDEN, "", null);

		static final Pruefung NICHT_ERREICHBAR = new Pruefung(Ergebnis.NICHT_ERREICHBAR, "", null);
	}

	static final int SUCHTREFFER = 5;

	private static final Logger log = LoggerFactory.getLogger(ArtistErkennung.class);

	private final ArtistQuellenProperties properties;

	private final Deezer deezer;

	private final Set<String> stoppliste;

	public ArtistErkennung(ArtistQuellenProperties properties, Deezer deezer) {
		this.properties = properties;
		this.deezer = deezer;
		this.stoppliste = properties.stoppliste().stream().map(PhpText::klein).map(String::strip).collect(Collectors.toSet());
	}

	/** Prüft einen Namen aus dem Titel (Kandidat vor „ - “). */
	public Pruefung pruefe(String kandidat) {
		if (!properties.aktiv()) {
			return Pruefung.NICHT_GEFUNDEN;
		}
		Optional<String> name = bereinigt(kandidat);
		if (name.isEmpty()) {
			return Pruefung.NICHT_GEFUNDEN;
		}
		try {
			List<Deezer.Artist> treffer = deezer.suche(name.get(), SUCHTREFFER);
			return bester(name.get(), treffer).filter(a -> passt(name.get(), a)).filter(deezer::hatBild)
					.map(a -> new Pruefung(Ergebnis.GEFUNDEN, name.get(), a)).orElse(Pruefung.NICHT_GEFUNDEN);
		}
		catch (QuelleNichtErreichbarException e) {
			log.warn("Artist-Erkennung: {}", e.getMessage());
			return Pruefung.NICHT_ERREICHBAR;
		}
	}

	/**
	 * Darf ein Deezer-Artist (z. B. aus {@code related}) neu angelegt werden? Gleiche Regeln wie bei der Erkennung, nur
	 * ohne Suche.
	 *
	 * @throws QuelleNichtErreichbarException wenn das Bild nicht geprüft werden kann
	 */
	public boolean anlegbar(Deezer.Artist artist) {
		String name = PhpText.klein(artist.name()).strip();
		return !aufStoppliste(name) && artist.fans() >= properties.fanSchwelle() && deezer.hatBild(artist);
	}

	/** Klein, Endungen abgeschnitten; leer, wenn nichts übrig bleibt oder der Name auf der Stoppliste steht. */
	Optional<String> bereinigt(String kandidat) {
		String name = PhpText.klein(kandidat).strip().replaceAll("\\s+", " ");
		boolean gekuerzt = true;
		while (gekuerzt) {
			gekuerzt = false;
			for (String endung : properties.endungen()) {
				String e = " " + PhpText.klein(endung).strip();
				if (name.endsWith(e) && name.length() > e.length()) {
					name = name.substring(0, name.length() - e.length()).strip();
					gekuerzt = true;
				}
			}
			if (name.endsWith(")") && name.contains(" (")) {
				// „name (live)“
				String innen = name.substring(name.lastIndexOf(" (") + 2, name.length() - 1).strip();
				if (properties.endungen().stream().map(PhpText::klein).anyMatch(innen::equals)) {
					name = name.substring(0, name.lastIndexOf(" (")).strip();
					gekuerzt = true;
				}
			}
		}
		return name.isEmpty() || aufStoppliste(name) ? Optional.empty() : Optional.of(name);
	}

	private boolean aufStoppliste(String name) {
		return stoppliste.contains(name) || List.of(name.split(" ")).stream().allMatch(stoppliste::contains);
	}

	private boolean passt(String name, Deezer.Artist artist) {
		String gefunden = PhpText.klein(artist.name()).strip();
		if (artist.fans() < properties.fanSchwelle() || aufStoppliste(gefunden)) {
			return false;
		}
		if (!name.contains(" ")) {
			return gefunden.equals(name);
		}
		return aehnlichkeitProzent(gefunden, name) > 70;
	}

	/** Der Treffer mit dem ähnlichsten Namen, bei Gleichstand der mit mehr Fans. */
	static Optional<Deezer.Artist> bester(String name, List<Deezer.Artist> treffer) {
		return treffer.stream().max(Comparator
				.comparingDouble((Deezer.Artist a) -> aehnlichkeitProzent(PhpText.klein(a.name()).strip(), name))
				.thenComparingLong(Deezer.Artist::fans));
	}

	/** PHP {@code similar_text(a, b, $prozent)} auf den UTF-8-Bytes. */
	public static double aehnlichkeitProzent(String a, String b) {
		byte[] x = a.getBytes(StandardCharsets.UTF_8);
		byte[] y = b.getBytes(StandardCharsets.UTF_8);
		if (x.length + y.length == 0) {
			return 0;
		}
		return gemeinsam(x, 0, x.length, y, 0, y.length) * 2.0 * 100.0 / (x.length + y.length);
	}

	private static int gemeinsam(byte[] x, int vonX, int bisX, byte[] y, int vonY, int bisY) {
		int max = 0;
		int posX = 0;
		int posY = 0;
		for (int p = vonX; p < bisX; p++) {
			for (int q = vonY; q < bisY; q++) {
				int l = 0;
				while (p + l < bisX && q + l < bisY && x[p + l] == y[q + l]) {
					l++;
				}
				if (l > max) {
					max = l;
					posX = p;
					posY = q;
				}
			}
		}
		if (max == 0) {
			return 0;
		}
		int summe = max;
		if (posX > vonX && posY > vonY) {
			summe += gemeinsam(x, vonX, posX, y, vonY, posY);
		}
		if (posX + max < bisX && posY + max < bisY) {
			summe += gemeinsam(x, posX + max, bisX, y, posY + max, bisY);
		}
		return summe;
	}
}
