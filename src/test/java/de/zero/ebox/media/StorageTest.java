package de.zero.ebox.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.zero.ebox.media.Storage.Bereich;

class StorageTest {

	@TempDir
	Path root;

	@TempDir
	Path fallback;

	@Test
	void dateienSortiertOhnePunktDateienUndUnterordner() throws IOException {
		Path set = Files.createDirectories(root.resolve("nodes/7"));
		Files.writeString(set.resolve("b.mp3"), "b");
		Files.writeString(set.resolve("a.mp3"), "a");
		Files.writeString(set.resolve(".upload-123"), "x");
		Files.createDirectory(set.resolve("unter"));

		assertThat(new Storage(new StorageProperties(root.toString(), null)).dateien(Bereich.SET, 7))
				.extracting(p -> p.getFileName().toString()).containsExactly("a.mp3", "b.mp3");
	}

	@Test
	void fehlendesVerzeichnisIstLeer() {
		assertThat(new Storage(new StorageProperties(root.toString(), "")).dateien(Bereich.SET, 7)).isEmpty();
	}

	@Test
	void ueberlagerungLiestErstRootDannFallback() throws IOException {
		Files.writeString(Files.createDirectories(fallback.resolve("nodes/7")).resolve("live.mp3"), "live");
		Files.writeString(Files.createDirectories(fallback.resolve("nodes/8")).resolve("live.mp3"), "live");
		Files.writeString(Files.createDirectories(root.resolve("nodes/8")).resolve("test.mp3"), "test");
		Storage storage = new Storage(new StorageProperties(root.toString(), fallback.toString()));

		assertThat(storage.dateien(Bereich.SET, 7)).containsExactly(fallback.resolve("nodes/7/live.mp3"));
		assertThat(storage.dateien(Bereich.SET, 8)).containsExactly(root.resolve("nodes/8/test.mp3"));
		assertThat(storage.nurImFallback(Bereich.SET, 7)).isTrue();
		assertThat(storage.nurImFallback(Bereich.SET, 8)).isFalse();
	}

	@Test
	void schreibenKopiertVerzeichnisAusDemFallback() throws IOException {
		Files.writeString(Files.createDirectories(fallback.resolve("nodes/7")).resolve("live.mp3"), "live");
		Storage storage = new Storage(new StorageProperties(root.toString(), fallback.toString()));

		Path neu = storage.dateiZumSchreiben(Bereich.SET, 7, "neu.mp3");
		Files.writeString(neu, "neu");

		assertThat(neu).isEqualTo(root.resolve("nodes/7/neu.mp3"));
		assertThat(root.resolve("nodes/7/live.mp3")).hasContent("live");
		assertThat(storage.dateien(Bereich.SET, 7)).extracting(p -> p.getFileName().toString())
				.containsExactly("live.mp3", "neu.mp3");
		assertThat(fallback.resolve("nodes/7")).isDirectoryNotContaining(p -> p.endsWith("neu.mp3"));
		try (var rest = Files.list(root.resolve("nodes"))) {
			assertThat(rest).extracting(p -> p.getFileName().toString()).containsExactly("7");
		}
	}

	@Test
	void schreibenOhneFallbackLegtVerzeichnisAn() {
		Storage storage = new Storage(new StorageProperties(root.toString(), null));

		assertThat(storage.verzeichnisZumSchreiben(Bereich.ARTIST, 3)).isDirectory()
				.isEqualTo(root.resolve("artistnodes/3"));
	}

	@Test
	void loeschenNurInRoot() throws IOException {
		Files.writeString(Files.createDirectories(fallback.resolve("nodes/7")).resolve("live.mp3"), "live");
		Files.writeString(Files.createDirectories(root.resolve("nodes/8")).resolve("test.mp3"), "test");
		Storage storage = new Storage(new StorageProperties(root.toString(), fallback.toString()));

		assertThat(storage.loeschen(Bereich.SET, 7, "live.mp3")).isFalse();
		assertThat(fallback.resolve("nodes/7/live.mp3")).exists();
		assertThat(storage.loeschen(Bereich.SET, 8, "test.mp3")).isTrue();
		assertThat(root.resolve("nodes/8/test.mp3")).doesNotExist();
	}

	@Test
	void unzulaessigeNamenUndNids() {
		Storage storage = new Storage(new StorageProperties(root.toString(), null));

		for (String name : new String[] { "", ".", "..", "../x.mp3", "a/b.mp3", "a\\b.mp3", "a\nb.mp3", "x".repeat(256) }) {
			assertThatThrownBy(() -> storage.dateiZumSchreiben(Bereich.SET, 7, name))
					.isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> storage.loeschen(Bereich.SET, 7, name)).isInstanceOf(IllegalArgumentException.class);
		}
		assertThatThrownBy(() -> storage.dateien(Bereich.SET, 0)).isInstanceOf(IllegalArgumentException.class);
		assertThat(storage.dateiZumSchreiben(Bereich.SET, 7, "Ä Set – 2026.mp3")).hasFileName("Ä Set – 2026.mp3");
	}
}
