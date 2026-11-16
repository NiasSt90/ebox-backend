-- Rollen aus Keycloak für Drupal-Sessions, die ebox-backend beim Login (user/login, Direct Grant) anlegt (E6).
-- Drupal kennt die Rolle Uploader nicht; ohne diese Tabelle hätte rssdl (Anmeldung per Session) nur die Drupal-Rollen.
-- Sessions ohne Zeile (von Drupal angelegt) bekommen weiter die Rollen aus Drupal. Kein Fremdschlüssel auf public.sessions.
CREATE TABLE session_rollen
(
    sid      VARCHAR(64)   NOT NULL PRIMARY KEY,
    rollen   VARCHAR(16)[] NOT NULL,
    angelegt TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE INDEX session_rollen_angelegt ON session_rollen (angelegt);
