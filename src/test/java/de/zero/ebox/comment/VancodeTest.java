package de.zero.ebox.comment;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class VancodeTest {

	@Test
	void wieDrupal() {
		assertThat(Vancode.aus(0)).isEqualTo("00");
		assertThat(Vancode.aus(1)).isEqualTo("01");
		assertThat(Vancode.aus(35)).isEqualTo("0z");
		assertThat(Vancode.aus(36)).isEqualTo("110");
		assertThat(Vancode.zahl("")).isZero();
		assertThat(Vancode.zahl("0z")).isEqualTo(35);
		assertThat(Vancode.zahl("110")).isEqualTo(36);
	}
}
