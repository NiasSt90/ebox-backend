package de.zero.ebox.artist;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionTemplate;

import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;
import tools.jackson.databind.json.JsonMapper;

/**
 * Artist-Bereinigung gegen das Szenario aus {@code difftest/aufbereitung/bereinigung-szenario.sql}; die Erwartung ist
 * der Zustand, den Drupals {@code mxlcron_del_unused_artists} und {@code mxlcron_del_evil_artists} im selben Szenario
 * hinterlassen ({@code bereinigung-orakel.php}, 2026-11-16).
 */
@SpringBootTest
@Import(SeededLegacyDatabaseTestConfiguration.class)
class ArtistBereinigungIntegrationTest {

	static final String DRUPAL = """
			{"artists" : [1001, 1002, 1003, 1004, 1005, 1006, 1007, 1008, 1009, 1010, 3003], "nodes" : [3003],
			 "revisionen" : [3003], "statistik" : [3003], "terms" : null, "aliase" : null, "aehnlich" : null,
			 "artistnids_2003" : "{1003}", "geaendert_2003" : true}""";

	@Autowired
	ArtistBereinigung bereinigung;

	@Autowired
	DSLContext dsl;

	@Autowired
	TransactionTemplate transaktion;

	@Test
	void wieDrupal() {
		String zustand = transaktion.execute(status -> {
			status.setRollbackOnly();
			for (String sql : ressource("szenario").split(";\\s*\\n")) {
				String ohneKommentare = sql.replaceAll("(?m)^--.*$", "").strip();
				if (!ohneKommentare.isEmpty()) {
					dsl.query(ohneKommentare).execute();
				}
			}
			assertThat(bereinigung.unbenutzte(100)).containsExactly(3001);
			assertThat(bereinigung.unzulaessige(100)).containsExactly(3002);
			bereinigung.unbenutzte(100).forEach(bereinigung::loeschen);
			bereinigung.unzulaessige(100).forEach(bereinigung::loeschen);
			return dsl.resultQuery(ressource("zustand").replaceAll("(?m)^--.*$", "")).fetchOne(0, String.class);
		});
		JsonMapper mapper = JsonMapper.builder().build();
		assertThat(mapper.readTree(zustand)).isEqualTo(mapper.readTree(DRUPAL));
		assertThat(bereinigung.loeschen(999999)).isFalse();
	}

	@Test
	void blacklistedBleibtAuchOhneSets() {
		transaktion.executeWithoutResult(status -> {
			status.setRollbackOnly();
			// 1010 radio edit: blacklisted, hängt nur als ähnlicher an 1009
			dsl.query("DELETE FROM mischungxl_term_artist_artist WHERE nid_dst = 1010").execute();
			dsl.query("UPDATE node SET created = 1, changed = 1 WHERE nid = 1010").execute();
			assertThat(bereinigung.unbenutzte(100)).doesNotContain(1010);
			dsl.query("UPDATE mischungxl_artist_nodes SET artisttype = 'normal' WHERE nid = 1010").execute();
			assertThat(bereinigung.unbenutzte(100)).as("gegenprobe").contains(1010);
		});
	}

	private static String ressource(String name) {
		try (InputStream in = ArtistBereinigungIntegrationTest.class
				.getResourceAsStream("/db/bereinigung/bereinigung-" + name + ".sql")) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}
}
