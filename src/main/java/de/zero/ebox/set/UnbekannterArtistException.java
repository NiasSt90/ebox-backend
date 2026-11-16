package de.zero.ebox.set;

/** Ein angegebener Artist-Name passt zu keinem oder zu mehreren Artists. */
public class UnbekannterArtistException extends RuntimeException {

	private final String name;

	public UnbekannterArtistException(String name, String grund) {
		super(grund);
		this.name = name;
	}

	public String name() {
		return name;
	}
}
