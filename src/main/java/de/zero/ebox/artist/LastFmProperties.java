package de.zero.ebox.artist;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param apiKey API-Key von Last.fm; leer = kein Abgleich (lokal, Tests)
 * @param url Basis-URL der API
 * @param zeitlimit für Anfragen beim Anlegen eines Sets (E6-Spec: synchron, kurz)
 */
@ConfigurationProperties("ebox.lastfm")
public record LastFmProperties(@DefaultValue("") String apiKey,
		@DefaultValue("https://ws.audioscrobbler.com/2.0/") String url, @DefaultValue("5s") Duration zeitlimit) {
}
