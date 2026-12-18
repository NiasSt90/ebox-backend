package de.zero.ebox.artist;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Freie Artist-Quellen statt Last.fm (E6/21): Deezer (Erkennung, Bilder, ähnliche Artists), MusicBrainz (Genres).
 *
 * @param aktiv false = keine Anfragen nach außen, neue Artists werden nicht erkannt (Abgleich-Werkzeuge, lokal)
 * @param deezerUrl Basis-URL der Deezer-API
 * @param musicbrainzUrl Basis-URL von MusicBrainz
 * @param musicbrainzAbstand Mindestabstand zwischen zwei MusicBrainz-Anfragen (deren Regel: höchstens 1/s)
 * @param userAgent für MusicBrainz verlangt (Name, Version, Kontakt); generisch, ohne persönliche Daten
 * @param fanSchwelle Mindestzahl Deezer-Fans ({@code nb_fan}) für einen neuen Artist (gemessen auf dem Prod-Dump)
 * @param stoppliste Namen, die nie als Artist erkannt oder angelegt werden (klein)
 * @param endungen Zusätze am Namensende, die vor der Suche abgeschnitten werden (klein)
 * @param zeitlimit je Anfrage (Erkennung läuft synchron beim Anlegen eines Sets)
 */
@ConfigurationProperties("ebox.artistquellen")
public record ArtistQuellenProperties(@DefaultValue("true") boolean aktiv,
		@DefaultValue("https://api.deezer.com") String deezerUrl,
		@DefaultValue("https://musicbrainz.org") String musicbrainzUrl,
		@DefaultValue("1100ms") Duration musicbrainzAbstand,
		@DefaultValue("ebox-backend/1.0 ( https://www.dj-junkies.de )") String userAgent,
		@DefaultValue("10") int fanSchwelle,
		@DefaultValue({ "radio", "radioshow", "radio show", "global", "live", "livestream", "live stream", "podcast", "show",
				"mix", "mixtape", "dj mix", "dj set", "set", "session", "sessions", "episode", "guest mix", "hearthis",
				"skiddle", "soundcloud", "mixcloud", "youtube", "twitch", "facebook", "instagram", "boiler room",
				"various artists" }) List<String> stoppliste,
		@DefaultValue({ "live", "presents", "present", "pres.", "pres", "mix", "dj set", "live set", "liveset", "set" })
		List<String> endungen,
		@DefaultValue("5s") Duration zeitlimit) {
}
