package de.zero.ebox.media;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.stream.Collectors;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Erzeugt Pfade {@code /media/<signatur>/<ablauf><filepathrelative>/<downloadfilename>}, wie sie nginx mit
 * {@code secure_link_md5 "$secure_link_expires$media_pfad/$media_name $media_secret"} prüft
 * ({@code deploy/edge/nginx/snippets/media.conf} im Infra-Repo). Signiert wird über die dekodierten Pfadteile.
 */
@Component
@EnableConfigurationProperties(MediaProperties.class)
public class SignierteUrl {

	private final MediaProperties properties;

	public SignierteUrl(MediaProperties properties) {
		this.properties = properties;
	}

	/**
	 * @param dateipfad {@code mischungxl_nodes_tracks.filepathrelative}, z. B. {@code /2001/listen.mp3}
	 * @param downloadName {@code downloadfilename}; letzter Pfadteil der URL
	 * @throws IllegalStateException ohne konfiguriertes Secret
	 */
	public String pfad(String dateipfad, String downloadName, Instant jetzt) {
		if (properties.secret().isBlank()) {
			throw new IllegalStateException("EBOX_MEDIA_SECRET ist nicht gesetzt, signierte Downloads sind nicht möglich");
		}
		String pfad = dateipfad.startsWith("/") ? dateipfad : "/" + dateipfad;
		long ablauf = jetzt.plus(properties.gueltigkeit()).getEpochSecond();
		String signatur = signatur(ablauf + pfad + "/" + downloadName + " " + properties.secret());
		return "/media/" + signatur + "/" + ablauf + kodiere(pfad) + "/" + rawurlencode(downloadName);
	}

	private static String signatur(String text) {
		try {
			byte[] md5 = MessageDigest.getInstance("MD5").digest(text.getBytes(StandardCharsets.UTF_8));
			return Base64.getUrlEncoder().withoutPadding().encodeToString(md5);
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private static String kodiere(String pfad) {
		return Arrays.stream(pfad.split("/", -1)).map(SignierteUrl::rawurlencode).collect(Collectors.joining("/"));
	}

	/** PHP {@code rawurlencode}: alles außer {@code A-Za-z0-9-_.~} prozentkodiert, Leerzeichen als {@code %20}. */
	static String rawurlencode(String text) {
		return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20").replace("*", "%2A").replace("%7E", "~");
	}
}
