package de.zero.ebox.legacy;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PhpQueryStringTest {

	@Test
	void skalareLetzterWertGewinnt() {
		PhpQueryString q = PhpQueryString.parse("s=a&s=b&leer=&ohne");
		assertThat(q.skalar("s")).isEqualTo("b");
		assertThat(q.skalar("leer")).isEmpty();
		assertThat(q.skalar("ohne")).isEmpty();
		assertThat(q.vorhanden("ohne")).isTrue();
		assertThat(q.skalar("fehlt")).isNull();
		assertThat(q.vorhanden("fehlt")).isFalse();
	}

	@Test
	void arrayNotation() {
		PhpQueryString q = PhpQueryString.parse("genre%5B%5D=1&genre[]=2&djs[0]=7&uid=5");
		assertThat(q.liste("genre")).containsExactly("1", "2");
		assertThat(q.liste("djs")).containsExactly("7");
		assertThat(q.liste("uid")).containsExactly("5");
		assertThat(q.liste("fehlt")).isEmpty();
		assertThat(q.skalar("genre")).as("Array ist kein Skalar").isNull();
	}

	@Test
	void dekodierungUndNamen() {
		PhpQueryString q = PhpQueryString.parse("s=deep+session%20041&a.b=1&x=%ZZ");
		assertThat(q.skalar("s")).isEqualTo("deep session 041");
		assertThat(q.skalar("a_b")).isEqualTo("1");
		assertThat(q.skalar("x")).isEqualTo("%ZZ");
	}

	@Test
	void leer() {
		assertThat(PhpQueryString.parse(null).vorhanden("s")).isFalse();
		assertThat(PhpQueryString.parse("").liste("s")).isEmpty();
	}
}
