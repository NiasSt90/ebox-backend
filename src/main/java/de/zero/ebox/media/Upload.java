package de.zero.ebox.media;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

import de.zero.ebox.media.Storage.Bereich;
import de.zero.ebox.node.PhpText;

/**
 * Nimmt eine hochgeladene Audiodatei für ein Set an (E6/12): Name bereinigen, als Punkt-Datei ins Set-Verzeichnis
 * streamen (der Track-Scan übersieht sie) und erst vollständig unter dem endgültigen Namen ablegen. Eine gleichnamige
 * Datei wird ersetzt. Bei Abbruch oder zu großer Datei bleibt nichts liegen.
 */
@Service
@EnableConfigurationProperties(UploadProperties.class)
public class Upload {

	/** Endungen wie Drupals {@code REGEX_AUDIO_FILE_EXTENSION}. */
	private static final Pattern AUDIO = Pattern.compile("(?i)^.+\\.(mp3|mp4|m4a|aac|flac|wav)$");

	private static final Logger log = LoggerFactory.getLogger(Upload.class);

	/** Datei abgelehnt (Name, Endung, Größe). */
	public static class AbgelehntException extends RuntimeException {

		private final boolean zuGross;

		AbgelehntException(String grund, boolean zuGross) {
			super(grund);
			this.zuGross = zuGross;
		}

		public boolean zuGross() {
			return zuGross;
		}
	}

	private final Storage storage;

	private final UploadProperties properties;

	public Upload(Storage storage, UploadProperties properties) {
		this.storage = storage;
		this.properties = properties;
	}

	/**
	 * @param laenge angekündigte Größe ({@code Content-Length}), -1 = unbekannt
	 * @return Name, unter dem die Datei liegt
	 * @throws AbgelehntException bei unzulässigem Namen, falscher Endung oder zu großer Datei
	 */
	public String annehmen(int nid, String dateiname, long laenge, InputStream daten) {
		String name = bereinigen(dateiname);
		long max = properties.maxGroesse().toBytes();
		if (laenge > max) {
			throw new AbgelehntException("Datei größer als " + properties.maxGroesse(), true);
		}
		Path ziel = storage.dateiZumSchreiben(Bereich.SET, nid, name);
		Path teil = ziel.resolveSibling(".upload-" + UUID.randomUUID());
		try {
			long geschrieben = 0;
			try (OutputStream out = Files.newOutputStream(teil)) {
				byte[] puffer = new byte[64 * 1024];
				int n;
				while ((n = daten.read(puffer)) >= 0) {
					geschrieben += n;
					if (geschrieben > max) {
						throw new AbgelehntException("Datei größer als " + properties.maxGroesse(), true);
					}
					out.write(puffer, 0, n);
				}
			}
			if (geschrieben == 0) {
				throw new AbgelehntException("Leere Datei", false);
			}
			try {
				Files.move(teil, ziel, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			}
			catch (AtomicMoveNotSupportedException e) {
				Files.move(teil, ziel, StandardCopyOption.REPLACE_EXISTING);
			}
			log.info("Upload nid {}: {} Bytes", nid, geschrieben);
			return name;
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		finally {
			try {
				Files.deleteIfExists(teil);
			}
			catch (IOException e) {
				log.warn("Teil-Upload nicht gelöscht: {}", teil, e);
			}
		}
	}

	/**
	 * Nur der letzte Pfadteil, ohne Steuerzeichen und führende Punkte, höchstens 255 Byte (Endung bleibt), Endung
	 * {@code mp3|mp4|m4a|aac|flac|wav}.
	 */
	static String bereinigen(String dateiname) {
		String name = dateiname.replace('\\', '/');
		name = name.substring(name.lastIndexOf('/') + 1);
		name = name.codePoints().filter(c -> !Character.isISOControl(c))
				.collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString().strip();
		name = name.replaceFirst("^\\.+", "");
		if (!AUDIO.matcher(name).matches()) {
			throw new AbgelehntException("Nur Audiodateien (mp3, mp4, m4a, aac, flac, wav)", false);
		}
		if (PhpText.strlen(name) > 255) {
			int punkt = name.lastIndexOf('.');
			String endung = name.substring(punkt).toLowerCase(Locale.ROOT);
			String basis = name.substring(0, punkt);
			while (PhpText.strlen(basis + endung) > 255) {
				basis = basis.substring(0, basis.offsetByCodePoints(basis.length(), -1));
			}
			name = basis + endung;
		}
		Storage.pruefeName(name);
		return name;
	}
}
