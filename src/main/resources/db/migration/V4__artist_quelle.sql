-- Kennungen eines Artists bei den freien Quellen, die Last.fm ersetzen (E6/21): Deezer (Bilder, ähnliche Artists) und
-- MusicBrainz (Genres). lastfm_artistinfo bleibt im Last.fm-Format (Android/SPA lesen es). Kein Fremdschlüssel auf
-- public.node (Drupal-Schema bleibt unberührt); Zeilen gelöschter Artists räumt die Artist-Bereinigung mit ab.
CREATE TABLE artist_quelle
(
    nid         INTEGER     NOT NULL PRIMARY KEY,
    deezer_id   BIGINT,
    mbid        VARCHAR(36),
    aktualisiert TIMESTAMPTZ NOT NULL DEFAULT now()
);
