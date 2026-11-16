package de.zero.ebox.media;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/** @param maxGroesse größte Datei je Upload (Entscheidung „Auslieferung und Upload“: 1 GB) */
@ConfigurationProperties("ebox.upload")
public record UploadProperties(@DefaultValue("1GB") DataSize maxGroesse) {
}
