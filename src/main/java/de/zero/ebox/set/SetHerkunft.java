package de.zero.ebox.set;

import java.util.Locale;
import java.util.Optional;

import org.jooq.DSLContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Herkunft der von ebox-backend angelegten Sets und ob sie noch unfertig sind (Tabelle {@code ebox.set_herkunft}).
 * Ein unfertiges Set hat status 0, war noch nie sichtbar und taucht in keinem Abgleich auf; es wird fertig, sobald
 * es zum ersten Mal veröffentlicht wird.
 */
@Service
public class SetHerkunft {

	/** Woher ein Set kommt. */
	public enum Herkunft {
		/** hochgeladen über ebox-backend */
		UPLOAD,
		/** von einem Importer (rssdl) über {@code POST js-api/node} angelegt */
		IMPORT,
		/** von einem Admin ohne Upload angelegt */
		MANUELL;

		String wert() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** Bedingung für SQL mit Alias {@code nid}-Spalte: das Set ist nicht unfertig. */
	static String nichtUnfertig(String nidSpalte) {
		return "NOT EXISTS (SELECT 1 FROM ebox.set_herkunft h WHERE h.nid = " + nidSpalte + " AND h.unfertig)";
	}

	private final DSLContext dsl;

	public SetHerkunft(DSLContext dsl) {
		this.dsl = dsl;
	}

	/** Vermerkt ein neu angelegtes Set; {@code unfertig}, wenn es mit status 0 angelegt wurde. */
	@Transactional
	public void anlegen(int nid, Herkunft herkunft, boolean unfertig) {
		dsl.query("INSERT INTO ebox.set_herkunft (nid, herkunft, unfertig) VALUES (?, ?, ?)", nid, herkunft.wert(),
				unfertig).execute();
	}

	/** Das Set ist veröffentlicht (status 1) und damit nicht mehr unfertig; ohne Zeile ohne Wirkung. */
	@Transactional
	public void veroeffentlicht(int nid) {
		dsl.query("UPDATE ebox.set_herkunft SET unfertig = false WHERE nid = ? AND unfertig", nid).execute();
	}

	/** leer = Alt-Set aus Drupal */
	@Transactional(readOnly = true)
	public Optional<Herkunft> herkunft(int nid) {
		return dsl.resultQuery("SELECT herkunft FROM ebox.set_herkunft WHERE nid = ?", nid).fetchOptional(0, String.class)
				.map(h -> Herkunft.valueOf(h.toUpperCase(Locale.ROOT)));
	}

	@Transactional(readOnly = true)
	public boolean unfertig(int nid) {
		return dsl.resultQuery("SELECT unfertig FROM ebox.set_herkunft WHERE nid = ?", nid).fetchOptional(0, Boolean.class)
				.orElse(false);
	}
}
