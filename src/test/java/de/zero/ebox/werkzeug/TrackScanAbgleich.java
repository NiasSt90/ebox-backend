package de.zero.ebox.werkzeug;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import de.zero.ebox.set.TrackScan;
import tools.jackson.databind.json.JsonMapper;

/**
 * Werkzeug für den Vergleich des Track-Scans mit Drupal (E6/05), kein Test: scannt die nids aus {@code abgleich.ein}
 * gegen eine bestehende Datenbank und ein Storage ({@code ebox.storage.root}), jede nid in einer zurückgerollten
 * Transaktion, und schreibt Tracks und Tags als JSON-Zeilen nach {@code abgleich.aus}. Schreibt bei Sets ID3 in die
 * Dateien – nur gegen ein Wegwerf-Storage laufen lassen.
 */
@EnabledIfSystemProperty(named = "abgleich.ein", matches = ".+")
@SpringBootTest(properties = { "spring.flyway.enabled=false", "ebox.jobs.score.enabled=false" })
class TrackScanAbgleich {

	@Autowired
	TrackScan scan;

	@Autowired
	DSLContext dsl;

	@Autowired
	TransactionTemplate transaktion;

	@Test
	void abgleichen() throws Exception {
		JsonMapper mapper = JsonMapper.builder().build();
		try (BufferedWriter aus = Files.newBufferedWriter(Path.of(System.getProperty("abgleich.aus")), StandardCharsets.UTF_8)) {
			for (String zeile : Files.readAllLines(Path.of(System.getProperty("abgleich.ein")))) {
				int nid = Integer.parseInt(zeile.trim());
				Map<String, Object> ergebnis = transaktion.execute(status -> {
					status.setRollbackOnly();
					scan.scannen(nid);
					Map<String, Object> e = new LinkedHashMap<>();
					e.put("nid", nid);
					e.put("tracks", dsl.resultQuery("""
							SELECT pos::text, filepathrelative, downloadfilename, filesize::text, mp3duration::text,
							       mp3frequency::text, mp3bitrate::text, mp3mode, artists, title, filemd5
							  FROM mischungxl_nodes_tracks WHERE nid = ? ORDER BY pos""", nid).fetchMaps());
					List<String> tags = dsl.resultQuery("""
							SELECT td.name FROM term_node tn JOIN node n ON n.vid = tn.vid JOIN term_data td USING (tid)
							  JOIN vocabulary v ON v.vid = td.vid WHERE n.nid = ? AND v.name = 'tags' ORDER BY 1""", nid)
							.fetch(0, String.class);
					e.put("tags", tags);
					return e;
				});
				aus.write(mapper.writeValueAsString(ergebnis));
				aus.newLine();
			}
		}
	}
}
