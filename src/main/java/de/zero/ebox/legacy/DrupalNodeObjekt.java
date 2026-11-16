package de.zero.ebox.legacy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jooq.DSLContext;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import de.zero.ebox.user.DrupalProperties;

/**
 * Das „rohe“ Node-Objekt, das Drupals Services für {@code GET js-api/node/{nid}} und {@code disableset} liefern (Vertrag
 * 4.14, 4.17) – nachgebaut für die Felder aus {@code node}, {@code node_revisions}, {@code mischungxl_nodes}, die
 * Tracks ({@code trackinfo}), Terms ({@code taxonomy}), Kommentar-Statistik und {@code uri}. Werte als Strings wie bei
 * PHP. Weggelassen sind Teile, die kein Client liest und die fremde Daten zeigen (Votes mit Namen, Kommentare, Scores,
 * vollständige Artist-Nodes).
 */
@Component
class DrupalNodeObjekt {

	private final DSLContext dsl;

	private final DrupalProperties drupal;

	DrupalNodeObjekt(DSLContext dsl, DrupalProperties drupal) {
		this.dsl = dsl;
		this.drupal = drupal;
	}

	/** Ein Set; leer, wenn es die nid nicht oder nicht als Set gibt. */
	Optional<Map<String, @Nullable Object>> laden(int nid) {
		Map<String, Object> zeile = dsl.resultQuery("""
				SELECT n.nid::text, n.type, n.language, n.uid::text, n.status::text, n.created::text, n.changed::text,
				       n.comment::text, n.promote::text, n.moderate::text, n.sticky::text, n.tnid::text, n.translate::text,
				       n.vid::text, r.uid::text AS revision_uid, n.title, r.body, r.teaser, r.log,
				       r.timestamp::text AS revision_timestamp, r.format::text, u.name, coalesce(u.picture, '') AS picture,
				       mn.setcreated::text, mn.fulltitle, mn.artistdetection_disabled::text, mn.replacetitle,
				       CASE WHEN mn.taxonomy_by_dj THEN 1 ELSE 0 END AS taxonomy_by_dj,
				       CASE WHEN mn.tagged THEN '1' ELSE '0' END AS tagged, mn.mxltype, mn.source,
				       coalesce(mn.artistnids::text, '{}') AS artistnids,
				       s.last_comment_timestamp::text, s.last_comment_name, s.comment_count::text
				  FROM node n
				  JOIN mischungxl_nodes mn ON mn.nid = n.nid
				  LEFT JOIN node_revisions r ON r.vid = n.vid
				  LEFT JOIN users u ON u.uid = n.uid
				  LEFT JOIN node_comment_statistics s ON s.nid = n.nid
				 WHERE n.nid = ? AND n.type = 'mischungxl'""", nid).fetchOneMap();
		if (zeile == null) {
			return Optional.empty();
		}
		Map<String, @Nullable Object> node = new LinkedHashMap<>(zeile);
		node.put("trackinfo", tracks(nid));
		node.put("taxonomy", terms(nid));
		node.put("uri", drupal.baseUrl() + "/js-api/node/" + nid);
		return Optional.of(node);
	}

	private List<Map<String, @Nullable Object>> tracks(int nid) {
		List<Map<String, @Nullable Object>> tracks = new ArrayList<>();
		for (Map<String, Object> t : dsl.resultQuery("""
				SELECT pos::text, filepathrelative, filesize::text, filemd5, downloadfilename, mp3duration::text,
				       mp3frequency::text, mp3bitrate::text, mp3mode, artists, title, nid::text
				  FROM mischungxl_nodes_tracks WHERE nid = ? ORDER BY pos""", nid).fetchMaps()) {
			Map<String, @Nullable Object> track = new LinkedHashMap<>(t);
			String artists = (String) t.get("artists");
			track.put("artists", artists == null || artists.isEmpty() ? List.of() : List.of(artists.split(", ")));
			tracks.add(track);
		}
		return tracks;
	}

	/** {@code taxonomy}: Objekt tid → Term wie {@code taxonomy_node_get_terms}. */
	private Map<String, Map<String, Object>> terms(int nid) {
		Map<String, Map<String, Object>> terms = new LinkedHashMap<>();
		for (Map<String, Object> t : dsl.resultQuery("""
				SELECT td.tid::text, td.vid::text, td.name, coalesce(td.description, '') AS description, td.weight::text
				  FROM term_node tn JOIN node n ON n.vid = tn.vid JOIN term_data td ON td.tid = tn.tid
				  JOIN vocabulary v ON v.vid = td.vid
				 WHERE n.nid = ? ORDER BY v.weight, td.weight, td.name""", nid).fetchMaps()) {
			terms.put((String) t.get("tid"), t);
		}
		return terms;
	}
}
