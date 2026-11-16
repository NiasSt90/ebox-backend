package de.zero.ebox.set;

import java.time.ZoneId;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param zeitzone Zeitzone für das Aufnahmedatum ({@code setcreated} = Mitternacht des Tages); wie Drupal
 *        ({@code constants.php}: {@code date_default_timezone_set('Europe/Berlin')})
 */
@ConfigurationProperties("ebox.sets")
public record SetProperties(@DefaultValue("Europe/Berlin") ZoneId zeitzone) {
}
