package de.zero.ebox.comment;

/** Drupals {@code int2vancode}/{@code vancode2int}: Längenpräfix plus Base36, sortiert als String richtig. */
final class Vancode {

	private Vancode() {
	}

	static String aus(int zahl) {
		String basis36 = Integer.toString(zahl, 36);
		return (char) (basis36.length() + '0' - 1) + basis36;
	}

	static int zahl(String vancode) {
		return vancode.length() <= 1 ? 0 : Integer.parseInt(vancode.substring(1), 36);
	}
}
