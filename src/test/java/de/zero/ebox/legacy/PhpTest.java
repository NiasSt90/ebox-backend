package de.zero.ebox.legacy;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PhpTest {

	@Test
	void intWieCast() {
		assertThat(Php.alsInt("1731400000.123")).isEqualTo(1731400000L);
		assertThat(Php.alsInt("12abc")).isEqualTo(12);
		assertThat(Php.alsInt(" 7")).isEqualTo(7);
		assertThat(Php.alsInt("-3")).isEqualTo(-3);
		assertThat(Php.alsInt("abc")).isZero();
		assertThat(Php.alsInt("")).isZero();
		assertThat(Php.alsInt(null)).isZero();
	}

	@Test
	void numerischerAnfangWieArithmetik() {
		assertThat(Php.numerischerAnfang("2.5")).isEqualTo(2.5);
		assertThat(Php.numerischerAnfang("30x")).isEqualTo(30.0);
		assertThat(Php.numerischerAnfang("x30")).isNull();
		assertThat(Php.numerischerAnfang("")).isNull();
	}

	@Test
	void boolWieFilterValidateBoolean() {
		assertThat(Php.alsBool("true")).isTrue();
		assertThat(Php.alsBool("On")).isTrue();
		assertThat(Php.alsBool("1")).isTrue();
		assertThat(Php.alsBool("yes")).isTrue();
		assertThat(Php.alsBool("false")).isFalse();
		assertThat(Php.alsBool("0")).isFalse();
		assertThat(Php.alsBool("")).isFalse();
		assertThat(Php.alsBool("off")).isFalse();
		assertThat(Php.alsBool("2")).isNull();
		assertThat(Php.alsBool("vielleicht")).isNull();
		assertThat(Php.alsBool(null)).isNull();
	}
}
