package de.zero.ebox.user;

import static de.zero.ebox.user.Rolle.ADMIN;
import static de.zero.ebox.user.Rolle.NUTZER;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class RolleTest {

	@Test
	void mischungxlIstNutzer() {
		assertThat(Rolle.ausDrupalRollen(List.of("mischungxl"))).containsExactly(NUTZER);
	}

	@Test
	void mAdminUndAdminSindAdminUndNutzer() {
		assertThat(Rolle.ausDrupalRollen(List.of("m-admin"))).containsExactlyInAnyOrder(ADMIN, NUTZER);
		assertThat(Rolle.ausDrupalRollen(List.of("admin"))).containsExactlyInAnyOrder(ADMIN, NUTZER);
	}

	@Test
	void uploaderWirdNieAusDrupalAbgeleitet() {
		assertThat(Rolle.ausDrupalRollen(List.of("mischungxl", "m-admin", "admin", "mischungxl-score", "authenticated user")))
				.doesNotContain(Rolle.UPLOADER);
	}

	@Test
	void andereRollenErgebenNichts() {
		assertThat(Rolle.ausDrupalRollen(List.of("mischungxl-score", "authenticated user", "anonymous user"))).isEmpty();
	}
}
