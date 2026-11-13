package de.zero.ebox.legacy;

import java.time.Instant;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import de.zero.ebox.media.SignierteUrl;
import de.zero.ebox.media.TrackDateien;
import de.zero.ebox.media.TrackDateien.TrackDatei;
import de.zero.ebox.user.AktuellerNutzer;
import de.zero.ebox.user.AktuellerNutzerErmittlung;
import de.zero.ebox.user.DrupalProperties;
import de.zero.ebox.user.DrupalRechte;

/**
 * {@code GET /mischungxl/download?nid=&trackname=} (Vertrag 5.1) wie Drupals {@code call_download}, aber mit
 * 302 auf eine signierte URL unter {@code /media/…} statt auf einen Symlink unter {@code /music/…}.
 * Kein Play-Eintrag.
 */
@RestController
class DownloadController {

	/** Drupal-Recht des Menüpunkts {@code mischungxl/download}. */
	static final String RECHT = "access mischungxl";

	private final AktuellerNutzerErmittlung nutzerErmittlung;

	private final DrupalRechte rechte;

	private final TrackDateien tracks;

	private final SignierteUrl signierteUrl;

	private final DrupalProperties drupal;

	DownloadController(AktuellerNutzerErmittlung nutzerErmittlung, DrupalRechte rechte, TrackDateien tracks,
			SignierteUrl signierteUrl, DrupalProperties drupal) {
		this.nutzerErmittlung = nutzerErmittlung;
		this.rechte = rechte;
		this.tracks = tracks;
		this.signierteUrl = signierteUrl;
		this.drupal = drupal;
	}

	@GetMapping("/mischungxl/download")
	ResponseEntity<String> download(HttpServletRequest request, LegacyParameter parameter) {
		// tokenauth gilt für mischungxl/* – ungültiger Token: 403 (UngueltigerTokenException)
		AktuellerNutzer nutzer = nutzerErmittlung.ermittle(request);
		if (!rechte.hat(nutzer.uid(), RECHT)) {
			return ResponseEntity.status(HttpStatus.FORBIDDEN).contentType(MediaType.TEXT_HTML)
					.body("<html><body><h1>Zugriff verweigert</h1></body></html>");
		}
		if (!parameter.vorhanden("nid")) {
			// drupal_goto(): Startseite
			return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, drupal.baseUrl() + "/").build();
		}
		String nidText = parameter.roh("nid");
		List<TrackDatei> dateien = Php.istNumerisch(nidText) ? tracks.vonSet((int) Php.alsInt(nidText)) : List.of();
		String basis = basisUrl(request);
		Instant jetzt = Instant.now();

		if (dateien.size() == 1) {
			return umleitung(basis, dateien.getFirst(), jetzt);
		}
		if (parameter.vorhanden("trackname")) {
			String trackname = parameter.roh("trackname");
			for (TrackDatei datei : dateien) {
				if (datei.downloadName().equals(trackname)) {
					return umleitung(basis, datei, jetzt);
				}
			}
			// Drupal: leere Seite mit 200
			return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body("<html><body></body></html>");
		}
		return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(linkliste(nidText, dateien));
	}

	private ResponseEntity<String> umleitung(String basis, TrackDatei datei, Instant jetzt) {
		return ResponseEntity.status(HttpStatus.FOUND)
				.header(HttpHeaders.LOCATION, basis + signierteUrl.pfad(datei.dateipfad(), datei.downloadName(), jetzt))
				// Drupal setzt den Typ vor drupal_goto()
				.header(HttpHeaders.CONTENT_TYPE, "audio/mpeg")
				.build();
	}

	/** {@code MxlSettings::get_drupal_root_url}: X-Forwarded-Proto/-Host hinter nginx, sonst der Host des Requests. */
	private static String basisUrl(HttpServletRequest request) {
		String host = request.getHeader("X-Forwarded-Host");
		if (host != null && !host.isBlank()) {
			String proto = request.getHeader("X-Forwarded-Proto");
			return (proto == null || proto.isBlank() ? "http" : proto) + "://" + host;
		}
		String hostHeader = request.getHeader(HttpHeaders.HOST);
		return request.getScheme() + "://" + (hostHeader != null ? hostHeader : request.getServerName());
	}

	/** {@code theme_mischungxl_download}: Linkliste der Tracks (nur ohne {@code trackname}). */
	private static String linkliste(@Nullable String nid, List<TrackDatei> dateien) {
		StringBuilder html = new StringBuilder("<html><body><p>");
		for (TrackDatei datei : dateien) {
			String name = HtmlUtils.htmlEscape(datei.downloadName());
			html.append("<a href=\"/mischungxl/download?nid=").append(HtmlUtils.htmlEscape(String.valueOf(nid)))
					.append("&amp;trackname=").append(name).append("\">").append(name).append("</a><br/>");
		}
		return html.append("</p></body></html>").toString();
	}
}
