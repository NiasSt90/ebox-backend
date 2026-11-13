package de.zero.ebox;

import static de.zero.ebox.db.legacy.Tables.ROLE;
import static org.assertj.core.api.Assertions.assertThat;

import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(LegacyDatabaseTestConfiguration.class)
class EboxApplicationIntegrationTest {

	@Autowired
	DSLContext dsl;

	@LocalServerPort
	int port;

	@Test
	void healthIsUp() {
		String body = RestClient.create("http://localhost:" + port).get()
				.uri("/actuator/health").retrieve().body(String.class);
		assertThat(body).contains("\"status\":\"UP\"");
	}

	@Test
	@Transactional
	void readsDrupalTableViaJooq() {
		dsl.insertInto(ROLE).set(ROLE.NAME, "testrolle").execute();

		assertThat(dsl.select(ROLE.NAME).from(ROLE).where(ROLE.NAME.eq("testrolle")).fetchOne(ROLE.NAME))
				.isEqualTo("testrolle");
	}

	@Test
	void flywayManagesOnlyEboxSchema() {
		assertThat(tableExists("ebox", "shedlock")).isTrue();
		assertThat(tableExists("ebox", "flyway_schema_history")).isTrue();
		assertThat(tableExists("public", "flyway_schema_history")).isFalse();
		assertThat(tableExists("public", "shedlock")).isFalse();
	}

	private boolean tableExists(String schema, String table) {
		return dsl.fetchExists(dsl.selectOne().from("information_schema.tables")
				.where("table_schema = ? and table_name = ?", schema, table));
	}
}
