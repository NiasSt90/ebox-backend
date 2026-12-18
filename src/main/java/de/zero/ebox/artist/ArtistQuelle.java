package de.zero.ebox.artist;

import org.jooq.DSLContext;
import org.jooq.Record;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/** Tabelle {@code ebox.artist_quelle}: Deezer-ID und MBID je Artist. */
@Component
public class ArtistQuelle {

	/** Gemerkte Kennungen; null = noch keine. */
	public record Kennungen(@Nullable Long deezerId, @Nullable String mbid) {
	}

	private final DSLContext dsl;

	public ArtistQuelle(DSLContext dsl) {
		this.dsl = dsl;
	}

	public Kennungen lesen(int nid) {
		Record r = dsl.resultQuery("SELECT deezer_id, mbid FROM ebox.artist_quelle WHERE nid = ?", nid).fetchOne();
		return r == null ? new Kennungen(null, null) : new Kennungen(r.get(0, Long.class), r.get(1, String.class));
	}

	public void deezerMerken(int nid, Long deezerId) {
		dsl.query("""
				INSERT INTO ebox.artist_quelle (nid, deezer_id) VALUES (?, ?)
				ON CONFLICT (nid) DO UPDATE SET deezer_id = excluded.deezer_id, aktualisiert = now()""", nid, deezerId).execute();
	}

	public void mbidMerken(int nid, String mbid) {
		dsl.query("""
				INSERT INTO ebox.artist_quelle (nid, mbid) VALUES (?, ?)
				ON CONFLICT (nid) DO UPDATE SET mbid = excluded.mbid, aktualisiert = now()""", nid, mbid).execute();
	}

	public void loeschen(int nid) {
		dsl.query("DELETE FROM ebox.artist_quelle WHERE nid = ?", nid).execute();
	}
}
