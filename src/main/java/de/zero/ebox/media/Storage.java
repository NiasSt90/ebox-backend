package de.zero.ebox.media;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Zugriff auf das Audio- und Bild-Storage ({@code nodes/<nid>/<datei>}, {@code artistnodes/<nid>/<datei>}).
 * <p>
 * Geschrieben und gelöscht wird nur in {@code root} und nur direkt in einem Verzeichnis {@code <bereich>/<nid>/}
 * (wie Drupals {@code FileDao::megasafe_unlink}). Mit Fallback (test) gilt die Überlagerung: Lesen erst aus
 * {@code root}, dann aus dem Fallback; vor dem ersten Schreiben in ein Verzeichnis, das nur im Fallback liegt, wird
 * es nach {@code root} kopiert, damit das Live-Storage unberührt bleibt.
 */
@Component
@EnableConfigurationProperties(StorageProperties.class)
public class Storage {

	/** Verzeichnisse im Storage. */
	public enum Bereich {
		SET("nodes"), ARTIST("artistnodes");

		private final String verzeichnis;

		Bereich(String verzeichnis) {
			this.verzeichnis = verzeichnis;
		}
	}

	private static final Logger log = LoggerFactory.getLogger(Storage.class);

	private final Path root;

	private final @Nullable Path fallback;

	public Storage(StorageProperties properties) {
		this.root = Path.of(properties.root()).toAbsolutePath().normalize();
		this.fallback = StringUtils.hasText(properties.readonlyFallback())
				? Path.of(properties.readonlyFallback()).toAbsolutePath().normalize()
				: null;
	}

	/**
	 * Dateien des Verzeichnisses zum Lesen: aus {@code root}, sonst aus dem Fallback; ohne Unterverzeichnisse und
	 * Punkt-Dateien (laufende Uploads), nach Namen sortiert. Fehlt das Verzeichnis: leer.
	 */
	public List<Path> dateien(Bereich bereich, int nid) {
		Optional<Path> verzeichnis = verzeichnisZumLesen(bereich, nid);
		if (verzeichnis.isEmpty()) {
			return List.of();
		}
		List<Path> dateien = new ArrayList<>();
		try (DirectoryStream<Path> inhalt = Files.newDirectoryStream(verzeichnis.get())) {
			for (Path datei : inhalt) {
				if (!datei.getFileName().toString().startsWith(".")
						&& Files.isRegularFile(datei, LinkOption.NOFOLLOW_LINKS)) {
					dateien.add(datei);
				}
			}
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		dateien.sort(Comparator.comparing(d -> d.getFileName().toString()));
		return dateien;
	}

	/** Das Verzeichnis, aus dem gelesen wird: {@code root}, sonst Fallback, sonst keines. */
	public Optional<Path> verzeichnisZumLesen(Bereich bereich, int nid) {
		Path eigenes = verzeichnis(root, bereich, nid);
		if (Files.isDirectory(eigenes, LinkOption.NOFOLLOW_LINKS)) {
			return Optional.of(eigenes);
		}
		if (fallback != null) {
			Path fremdes = verzeichnis(fallback, bereich, nid);
			if (Files.isDirectory(fremdes, LinkOption.NOFOLLOW_LINKS)) {
				return Optional.of(fremdes);
			}
		}
		return Optional.empty();
	}

	/**
	 * Das Verzeichnis in {@code root}, in das geschrieben wird; legt es an, bei Überlagerung als Kopie des
	 * Fallback-Verzeichnisses.
	 */
	public Path verzeichnisZumSchreiben(Bereich bereich, int nid) {
		Path ziel = verzeichnis(root, bereich, nid);
		if (Files.isDirectory(ziel, LinkOption.NOFOLLOW_LINKS)) {
			return ziel;
		}
		try {
			Files.createDirectories(ziel.getParent());
			Path quelle = fallback == null ? null : verzeichnis(fallback, bereich, nid);
			if (quelle == null || !Files.isDirectory(quelle, LinkOption.NOFOLLOW_LINKS)) {
				try {
					Files.createDirectory(ziel);
				}
				catch (FileAlreadyExistsException e) {
					// parallel angelegt
				}
				return ziel;
			}
			// erst vollständig kopieren, dann umbenennen: ein halb kopiertes Verzeichnis würde den Fallback verdecken
			Path kopie = ziel.resolveSibling(".kopie-" + nid + "-" + UUID.randomUUID());
			Files.createDirectory(kopie);
			try (DirectoryStream<Path> inhalt = Files.newDirectoryStream(quelle)) {
				for (Path datei : inhalt) {
					if (Files.isRegularFile(datei, LinkOption.NOFOLLOW_LINKS)) {
						Files.copy(datei, kopie.resolve(datei.getFileName().toString()), StandardCopyOption.COPY_ATTRIBUTES);
					}
				}
			}
			try {
				Files.move(kopie, ziel, StandardCopyOption.ATOMIC_MOVE);
				log.info("Überlagerung: {}/{} aus dem Fallback kopiert", bereich.verzeichnis, nid);
			}
			catch (IOException e) {
				if (!Files.isDirectory(ziel, LinkOption.NOFOLLOW_LINKS)) {
					throw e;
				}
				loeschenRekursiv(kopie); // parallel kopiert
			}
			return ziel;
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Pfad einer Datei zum Schreiben (Verzeichnis wird bei Bedarf angelegt bzw. kopiert).
	 *
	 * @throws IllegalArgumentException bei unzulässigem Dateinamen
	 */
	public Path dateiZumSchreiben(Bereich bereich, int nid, String name) {
		pruefeName(name);
		return verzeichnisZumSchreiben(bereich, nid).resolve(name);
	}

	/**
	 * Löscht eine Datei in {@code root}; Dateien, die nur im Fallback liegen, bleiben unberührt.
	 *
	 * @return true, wenn eine Datei gelöscht wurde
	 */
	public boolean loeschen(Bereich bereich, int nid, String name) {
		pruefeName(name);
		Path datei = verzeichnis(root, bereich, nid).resolve(name);
		try {
			return Files.isRegularFile(datei, LinkOption.NOFOLLOW_LINKS) && Files.deleteIfExists(datei);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Löscht das ganze Verzeichnis in {@code root} (Drupals {@code FileDao::rmr} beim Löschen eines Artists); im Fallback
	 * bleibt alles.
	 */
	public void verzeichnisLoeschen(Bereich bereich, int nid) {
		Path verzeichnis = verzeichnis(root, bereich, nid);
		if (!Files.isDirectory(verzeichnis, LinkOption.NOFOLLOW_LINKS)) {
			return;
		}
		try {
			loeschenRekursiv(verzeichnis);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** true, wenn das Verzeichnis nur im read-only Fallback liegt (Speicher-Cleanup löscht dort nichts). */
	public boolean nurImFallback(Bereich bereich, int nid) {
		return fallback != null && !Files.isDirectory(verzeichnis(root, bereich, nid), LinkOption.NOFOLLOW_LINKS)
				&& Files.isDirectory(verzeichnis(fallback, bereich, nid), LinkOption.NOFOLLOW_LINKS);
	}

	/**
	 * Dateiname direkt im Set- bzw. Artist-Verzeichnis: kein Pfadtrenner, keine Steuerzeichen, nicht {@code .}/{@code ..},
	 * höchstens 255 Byte (Dateisystem-Grenze, {@code mischungxl_nodes_tracks.filepathrelative}).
	 */
	public static void pruefeName(String name) {
		if (name.isEmpty() || name.equals(".") || name.equals("..") || name.getBytes(StandardCharsets.UTF_8).length > 255
				|| name.chars().anyMatch(c -> c == '/' || c == '\\' || Character.isISOControl(c))) {
			throw new IllegalArgumentException("Unzulässiger Dateiname");
		}
	}

	private static Path verzeichnis(Path wurzel, Bereich bereich, int nid) {
		if (nid <= 0) {
			throw new IllegalArgumentException("nid muss positiv sein: " + nid);
		}
		return wurzel.resolve(bereich.verzeichnis).resolve(Integer.toString(nid));
	}

	private static void loeschenRekursiv(Path verzeichnis) throws IOException {
		try (Stream<Path> alle = Files.walk(verzeichnis)) {
			for (Path p : alle.sorted(Comparator.reverseOrder()).toList()) {
				Files.deleteIfExists(p);
			}
		}
	}
}
