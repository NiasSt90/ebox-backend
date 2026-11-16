-- Szenario für den Abgleich der Artist-Bereinigung (E6/08) auf dem Seed. Läuft in der Transaktion des Orakels bzw.
-- Werkzeugs und wird mit ihr zurückgerollt.
-- 3001 unbenutzt und alt (mit Alias, Genre, Kommentar-Statistik, Ähnlichkeit) → gelöscht
-- 3002 unzulässiger Name ("ñ"), hängt an Set 2003 → gelöscht, 2003 verliert ihn und wird geändert
-- 3003 unbenutzt, aber gerade angelegt → bleibt (Schonfrist 3 h)
INSERT INTO node_revisions (nid, vid, uid, title, body, teaser, log, timestamp, format) VALUES
  (3001, 3001, 0, 'alte crew', '', '', '', 1700000000, 0),
  (3002, 3002, 0, 'dj ñandu', '', '', '', 1700000000, 0),
  (3003, 3003, 0, 'neue crew', '', '', '', extract(epoch FROM now())::integer, 0);
INSERT INTO node (nid, vid, type, language, title, uid, status, created, changed, comment, promote, moderate, sticky, tnid, translate) VALUES
  (3001, 3001, 'mischungxlartist', 'de', 'alte crew', 0, 1, 1700000000, 1700000000, 0, 0, 0, 0, 0, 0),
  (3002, 3002, 'mischungxlartist', 'de', 'dj ñandu', 0, 1, 1700000000, 1700000000, 0, 0, 0, 0, 0, 0),
  (3003, 3003, 'mischungxlartist', 'de', 'neue crew', 0, 1, extract(epoch FROM now())::integer, extract(epoch FROM now())::integer, 0, 0, 0, 0, 0, 0);
INSERT INTO node_comment_statistics (nid, last_comment_timestamp, last_comment_name, last_comment_uid, comment_count) VALUES
  (3001, 1700000000, NULL, 0, 0), (3002, 1700000000, NULL, 0, 0), (3003, 1700000000, NULL, 0, 0);
INSERT INTO mischungxl_artist_nodes (nid, name, aliases, country, lastfm_artistinfo, lastfm_artistname, lastfm_artistinfo_timestamp, artisttype, lastfm_errorcount, lastfm_nexttry, lastfm_img_local) VALUES
  (3001, 'alte crew', '{"die alten"}', '', '', '', 0, 'normal', 0, 2000000000, false),
  (3002, 'dj ñandu', '{}', '', '', '', 0, 'normal', 0, 2000000000, false),
  (3003, 'neue crew', '{}', '', '', '', 0, 'normal', 0, 2000000000, false);
INSERT INTO term_node (nid, vid, tid) VALUES (3001, 3001, 20), (3002, 3002, 117);
INSERT INTO url_alias (src, dst, language) VALUES ('node/3001', 'dj/alte-crew', ''), ('node/3001/feed', 'dj/alte-crew/feed', '');
INSERT INTO mischungxl_term_artist_artist (nid_src, nid_dst, match, last_update) VALUES (3001, 1001, 0.5, 1700000000), (3002, 1003, 0.7, 1700000000), (1003, 3002, 0.7, 1700000000);
UPDATE mischungxl_nodes SET artistnids = '{1003,3002}' WHERE nid = 2003;
