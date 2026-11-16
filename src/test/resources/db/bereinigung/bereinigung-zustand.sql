-- Zustand nach der Artist-Bereinigung (E6/08), als eine JSON-Zeile; "changed" nur als „seit Szenario geändert“.
SELECT json_build_object(
  'artists', (SELECT json_agg(nid ORDER BY nid) FROM mischungxl_artist_nodes WHERE nid >= 1001),
  'nodes', (SELECT json_agg(nid ORDER BY nid) FROM node WHERE nid IN (3001, 3002, 3003)),
  'revisionen', (SELECT json_agg(nid ORDER BY nid) FROM node_revisions WHERE nid IN (3001, 3002, 3003)),
  'statistik', (SELECT json_agg(nid ORDER BY nid) FROM node_comment_statistics WHERE nid IN (3001, 3002, 3003)),
  'terms', (SELECT json_agg(nid || ':' || tid ORDER BY nid, tid) FROM term_node WHERE nid IN (3001, 3002, 3003)),
  'aliase', (SELECT json_agg(src ORDER BY src) FROM url_alias WHERE src LIKE 'node/300_%'),
  'aehnlich', (SELECT json_agg(nid_src || '>' || nid_dst ORDER BY nid_src, nid_dst) FROM mischungxl_term_artist_artist WHERE 3000 < ANY(ARRAY[nid_src, nid_dst])),
  'artistnids_2003', (SELECT artistnids::text FROM mischungxl_nodes WHERE nid = 2003),
  'geaendert_2003', (SELECT changed > extract(epoch FROM now())::integer - 600 FROM node WHERE nid = 2003)
);
