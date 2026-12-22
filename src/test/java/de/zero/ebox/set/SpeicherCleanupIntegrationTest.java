package de.zero.ebox.set;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;
import de.zero.ebox.set.SetHerkunft.Herkunft;

@SpringBootTest(properties = { "ebox.jobs.cleanup.grenze-gb=1", "ebox.jobs.cleanup.trockenlauf=false" })
@Import(SeededLegacyDatabaseTestConfiguration.class)
class SpeicherCleanupIntegrationTest {

	static final Path STORAGE;

	static {
		try {
			STORAGE = Files.createTempDirectory("cleanup");
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	@DynamicPropertySource
	static void storage(DynamicPropertyRegistry registry) {
		registry.add("ebox.storage.root", () -> STORAGE.resolve("root").toString());
		registry.add("ebox.storage.readonly-fallback", () -> STORAGE.resolve("fallback").toString());
	}

	@Autowired
	SpeicherCleanup cleanup;

	@Autowired
	SetHerkunft herkunft;

	@Autowired
	DSLContext dsl;

	@AfterEach
	void zuruecksetzen() {
		dsl.query("DELETE FROM ebox.set_herkunft").execute();
	}

	@Test
	void kandidatenNurImportSetsOhneInteresse() {
		List<Integer> kandidaten = cleanup.kandidaten(100);

		assertThat(kandidaten).isNotEmpty().allMatch(nid -> nid >= 2001 && nid <= 2012);
		assertThat(kandidaten).as("Bookmark von nutzer (Seed)").doesNotContain(2001);
		int erster = kandidaten.getFirst();
		herkunft.anlegen(erster, Herkunft.UPLOAD, false);
		assertThat(cleanup.kandidaten(100)).as("hochgeladen: nie").doesNotContain(erster);
	}

	@Test
	void deaktivierteSetsZaehlenNicht() {
		long vorher = cleanup.belegtBytes();
		Long einSet = dsl.resultQuery("SELECT sum(filesize::bigint) FROM mischungxl_nodes_tracks WHERE nid = 2003").fetchOne(0, Long.class);
		assertThat(einSet).isPositive();
		dsl.query("UPDATE node SET status = 0 WHERE nid = 2003").execute();
		try {
			assertThat(cleanup.belegtBytes()).as("Track-Zeilen bleiben, die Dateien nicht").isEqualTo(vorher - einSet);
		}
		finally {
			dsl.query("UPDATE node SET status = 1 WHERE nid = 2003").execute();
		}
	}

	@Test
	void bereinigtUeberDerGrenze() throws IOException {
		assertThat(cleanup.belegtGb()).as("Seed: realistische Dateigrößen, zusammen etwa 2 GB").isGreaterThan(1);

		int set = cleanup.kandidaten(100).getFirst();
		int nurLive = cleanup.kandidaten(100).get(1);
		String datei = dsl.resultQuery("SELECT filepathrelative FROM mischungxl_nodes_tracks WHERE nid = ? LIMIT 1", set)
				.fetchOne(0, String.class);
		Path imRoot = Files.createDirectories(STORAGE.resolve("root/nodes/" + set)).resolve(datei.substring(datei.lastIndexOf('/') + 1));
		Files.writeString(imRoot, "x");
		Files.createDirectories(STORAGE.resolve("fallback/nodes/" + nurLive));
		List<org.jooq.Record> tracksVorher = dsl.resultQuery("SELECT * FROM mischungxl_nodes_tracks WHERE nid = ?", set).fetch();
		try {
			assertThat(cleanup.laufen(2)).isEqualTo(1);

			assertThat(dsl.resultQuery("SELECT status FROM node WHERE nid = ?", set).fetchOne(0, Integer.class)).isZero();
			assertThat(dsl.fetchCount(dsl.selectFrom("mischungxl_nodes_tracks").where("nid = ?", set))).isZero();
			assertThat(imRoot).doesNotExist();
			assertThat(dsl.resultQuery("SELECT status FROM node WHERE nid = ?", nurLive).fetchOne(0, Integer.class))
					.as("liegt nur im Fallback").isEqualTo(1);
		}
		finally {
			for (org.jooq.Record t : tracksVorher) {
				dsl.insertInto(org.jooq.impl.DSL.table("mischungxl_nodes_tracks")).set(t.intoMap()).execute();
			}
			dsl.query("UPDATE node SET status = 1 WHERE nid = ?", set).execute();
		}
	}
}
