package de.zero.ebox.media;

import java.util.List;

import org.jooq.DSLContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Dateien der Tracks eines Sets ({@code mischungxl_nodes_tracks}), in Reihenfolge der Position. */
@Service
public class TrackDateien {

	private final DSLContext dsl;

	public TrackDateien(DSLContext dsl) {
		this.dsl = dsl;
	}

	/** Leer für unbekannte nids und Nodes ohne Tracks (Drupal: {@code node_load} liefert keine {@code trackinfo}). */
	@Transactional(readOnly = true)
	public List<TrackDatei> vonSet(int nid) {
		return dsl.resultQuery("""
				SELECT t.filepathrelative, t.downloadfilename
				  FROM mischungxl_nodes_tracks t
				  JOIN node n ON n.nid = t.nid
				 WHERE t.nid = ?
				 ORDER BY t.pos
				""", nid).fetch(r -> new TrackDatei(r.get(0, String.class), r.get(1, String.class)));
	}

	/**
	 * @param dateipfad relativ zu {@code nodes/} im Storage
	 * @param downloadName Dateiname für Nutzer und Clients
	 */
	public record TrackDatei(String dateipfad, String downloadName) {
	}
}
