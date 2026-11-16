-- Herkunft der Sets, die ebox-backend anlegt (E6), und ob sie noch unfertig sind.
-- Unfertig = mit status 0 angelegt und noch nie veröffentlicht (Upload ohne erfolgreichen Track-Scan, rssdl vor dem PUT);
-- solche Sets erfahren Clients nicht (modifiedsets), sie sind auch keine deaktivierten Sets.
-- Sets ohne Zeile sind Alt-Sets aus Drupal. Kein Fremdschlüssel auf public.node (Drupal-Schema bleibt unberührt).
CREATE TABLE set_herkunft
(
    nid      INTEGER     NOT NULL PRIMARY KEY,
    herkunft VARCHAR(16) NOT NULL CHECK (herkunft IN ('upload', 'import', 'manuell')),
    unfertig BOOLEAN     NOT NULL,
    angelegt TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX set_herkunft_unfertig ON set_herkunft (nid) WHERE unfertig;
