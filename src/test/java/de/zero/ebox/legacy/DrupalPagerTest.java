package de.zero.ebox.legacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class DrupalPagerTest {

	@Test
	void standardUndSeite() {
		assertThat(DrupalPager.berechne(null, 30, null, () -> 100)).isEqualTo(new DrupalPager(0, 30));
		assertThat(DrupalPager.berechne("10", 30, "2", () -> 100)).isEqualTo(new DrupalPager(20, 10));
		assertThat(DrupalPager.berechne("10", 30, "1,5", () -> 100)).isEqualTo(new DrupalPager(10, 10));
	}

	@Test
	void zuGrosseSeiteLiefertLetzteSeite() {
		assertThat(DrupalPager.berechne("10", 30, "99", () -> 25)).isEqualTo(new DrupalPager(20, 10));
		assertThat(DrupalPager.berechne("10", 30, "-4", () -> 25)).isEqualTo(new DrupalPager(0, 10));
		assertThat(DrupalPager.berechne("10", 30, "3", () -> 0)).isEqualTo(new DrupalPager(0, 10));
	}

	@Test
	void ungueltigesLimit() {
		assertThat(DrupalPager.berechne("0", 30, null, () -> 5).liefertNichts()).isTrue();
		assertThatThrownBy(() -> DrupalPager.berechne("abc", 30, null, () -> 5)).isInstanceOf(IllegalArgumentException.class);
		assertThat(DrupalPager.berechne("-2", 30, null, () -> 5).liefertNichts()).isTrue();
		assertThat(DrupalPager.berechne("2.5", 30, "1", () -> 5)).isEqualTo(new DrupalPager(2, 2));
	}
}
