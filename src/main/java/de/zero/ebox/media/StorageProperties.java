package de.zero.ebox.media;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param root Storage-Wurzel mit {@code nodes/} und {@code artistnodes/}; hier wird geschrieben
 * @param readonlyFallback nur auf test: das Live-Storage, read-only eingehängt. Gelesen wird zuerst {@code root},
 *        dann der Fallback (Überlagerung, Entscheidung „Betrieb &amp; Backups“). Leer = keiner.
 */
@ConfigurationProperties("ebox.storage")
public record StorageProperties(String root, @Nullable String readonlyFallback) {
}
