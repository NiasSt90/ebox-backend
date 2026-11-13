package de.zero.ebox.media;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param secret gemeinsames Secret mit nginx ({@code MEDIA_SECRET_<ENV>} der edge-{@code .env}); leer = Downloads
 *        nicht möglich
 * @param gueltigkeit wie lange eine signierte URL gilt
 */
@ConfigurationProperties("ebox.media")
public record MediaProperties(@DefaultValue("") String secret, @DefaultValue("24h") Duration gueltigkeit) {
}
