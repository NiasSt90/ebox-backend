-- =============================================================================
-- Seed-Datensatz für das Drupal-Schema von mischungxl (Schema "public")
-- =============================================================================
--
-- Kleiner, in sich stimmiger Datenstand für die lokale Umgebung, für Agenten und
-- für Testcontainers-Tests. Wird NACH src/main/resources/db/legacy-schema.sql in
-- eine leere Datenbank geladen (psql, ON_ERROR_STOP). Das Schema bleibt
-- unverändert (ADR 0001), hier stehen nur Daten.
--
-- Alle Namen, Mail-Adressen, Passwörter, Tokens und Inhalte sind erfunden.
-- Aus dem alten Dump von 2020 stammen nur Konfigurationstabellen ohne
-- Personenbezug (Teil A, siehe dort).
--
-- -----------------------------------------------------------------------------
-- Dev-Zugangsdaten (Passwort = "dev-<name>", in users.pass als ungesalzenes MD5)
-- -----------------------------------------------------------------------------
--   uid  name      Passwort       Token             Rollen (rid)                      Glossar-Rolle
--   1    admin     dev-admin      devtokenadmin     admin 12, m-admin 7, mischungxl 9 Drupal-Superuser
--   2    nutzer    dev-nutzer     devtokennutzer    mischungxl 9                      Nutzer
--   3    uploader  dev-uploader   devtokenuploader  mischungxl 9                      Uploader
--   4    madmin    dev-madmin     devtokenmadmin    m-admin 7, mischungxl 9           Admin
--   5    rssdl     dev-rssdl      devtokenrssdl     m-admin 7, mischungxl 9           Import-Konto (Admin-Rechte)
--   uid 0 ist der anonyme Drupal-Nutzer. Mail-Adressen: <name>@example.org.
--
-- Uploader: Bis Keycloak gibt es dafür keine eigene Drupal-Rolle. Der Uploader
-- hat deshalb die Rolle "mischungxl", die heute schon "create mischungxl" und
-- "edit own mischungxl" hat; als Uploader erkennbar ist er nur an seinen Sets
-- (Eigentümer, mxltype 'Webinterface'). Achtung: Die Upload-Seite
-- mischungxl/upload verlangt in Drupal "administer mischungxl".
--
-- -----------------------------------------------------------------------------
-- Inhalte
-- -----------------------------------------------------------------------------
--   Artists  nid 1001-1010 (djid 1-10, vid = nid)
--     1001 nova kestrel (Alias "dj nova"), 1002 marlo venn, 1003 halden frost,
--     1004 ilka sommer, 1005 tide machine, 1006 quarzwerk, 1007 oskar brandt,
--     1008 velvet orbit, 1009 mira solenne,
--     1010 radio edit = Blacklist (artisttype 'blacklisted', hängt als ähnlicher
--          Artist an 1009, damit die Artist-Bereinigung ihn nicht löscht)
--     Bilder (lastfm_img_local) für 1001, 1002, 1003, 1008 unter
--     http://localhost:8080/artist/<nid>/<WxH>-000000-80-0-0.jpg
--   Sets     nid 2001-2020 (vid = nid)
--     2001-2012  Import-Sets (Eigentümer rssdl, mxltype 'rss')
--                2005 hat zwei Tracks, 2010 ist ein Album mit sieben Tracks
--     2013-2017  hochgeladene Sets des Uploaders (mxltype 'Webinterface');
--                2017 ohne Artist, Genre manuell (taxonomy_by_dj = false)
--     2018       hochgeladenes Set des Admins madmin
--     2019       unsichtbar: aktiv, aber noch ohne Track (Import, rssdl)
--     2020       deaktiviert: node.status = 0 (Import, rssdl)
--   Votes (nodevote), Bookmarks, Play-Meldungen (mischungxl_listening und _log),
--   ein Kommentar (cid 1 an Set 2001), Preset-Filter 1-4 (Eigentümer madmin)
--   und ein eigener Filter 5 des Nutzers.
--   Scores (mischungxl_scores) für nutzer und madmin an allen aktiven Sets,
--   mit verschiedenen Summen (deterministische Sortierung); sonst entstehen sie
--   im stündlichen Score-Job.
--
-- Alle Sets haben need_update = false, damit Drupals Minuten-Cron sie nicht neu
-- aufbereitet. lastfm_nexttry liegt in 2033, damit kein Last.fm-Abgleich läuft.
-- Track-Dateien und Artist-Bilder erzeugt scripts/make-test-audio.sh im
-- Infra-Repo (Storage-Verzeichnis: nodes/<nid>/<datei>, artistnodes/<nid>/<datei>).
-- =============================================================================

SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;

BEGIN;

-- =============================================================================
-- Teil A: Drupal-Konfiguration
-- =============================================================================
-- Ohne diese Zeilen startet Drupal nicht (Modulliste in "system") und kennt
-- weder Rollen, Node-Typen, Vokabulare noch den REST-Endpunkt. Übernommen aus
-- den Konfigurationstabellen des Dumps von 2020 (ohne Personenbezug), gekürzt
-- auf aktive Module, das Theme manitoba und die Vokabulare 2, 10 und 11.

-- system: aktive Module und Themes (nur status = 1)
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('themes/engines/phptemplate/phptemplate.engine', 'phptemplate', 'theme_engine', '', 1, 0, 0, -1, 0, NULL);
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/modules/author_pane/author_pane.module', 'author_pane', 'module', '', 1, 0, 0, 0, 0, 'a:9:{s:4:"name";s:11:"Author Pane";s:11:"description";s:93:"Gathers information from core and user related contrib modules and displays it in a template.";s:4:"core";s:3:"6.x";s:7:"version";s:7:"6.x-2.3";s:7:"project";s:11:"author_pane";s:9:"datestamp";s:10:"1325267737";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('modules/block/block.module', 'block', 'module', 'Controls the boxes that are displayed around the main content.', 1, 0, 0, 0, 0, 'a:10:{s:4:"name";s:5:"Block";s:11:"description";s:62:"Controls the boxes that are displayed around the main content.";s:7:"package";s:15:"Core - required";s:7:"version";s:4:"6.38";s:4:"core";s:3:"6.x";s:7:"project";s:6:"drupal";s:9:"datestamp";s:10:"1456343372";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/themes/manitoba/manitoba.info', 'manitoba', 'theme', 'themes/engines/phptemplate/phptemplate.engine', 1, 0, 0, -1, 0, 'a:13:{s:4:"name";s:8:"manitoba";s:11:"description";s:14:"manitoba theme";s:7:"version";s:3:"6.3";s:4:"core";s:3:"6.x";s:6:"engine";s:11:"phptemplate";s:7:"project";s:6:"drupal";s:9:"datestamp";s:10:"1215640509";s:7:"regions";a:7:{s:7:"content";s:7:"content";s:8:"top_menu";s:8:"top menu";s:17:"banner_right_menu";s:17:"banner right menu";s:4:"left";s:12:"sidebar left";s:6:"footer";s:14:"footer message";s:5:"right";s:13:"sidebar right";s:8:"adminbar";s:9:"admin bar";}s:8:"features";a:10:{i:0;s:20:"comment_user_picture";i:1;s:7:"favicon";i:2;s:7:"mission";i:3;s:4:"logo";i:4;s:4:"name";i:5;s:17:"node_user_picture";i:6;s:6:"search";i:7;s:6:"slogan";i:8;s:13:"primary_links";i:9;s:15:"secondary_links";}s:11:"stylesheets";a:1:{s:3:"all";a:1:{s:9:"style.css";s:35:"sites/all/themes/manitoba/style.css";}}s:7:"scripts";a:1:{s:9:"script.js";s:35:"sites/all/themes/manitoba/script.js";}s:10:"screenshot";s:40:"sites/all/themes/manitoba/screenshot.png";s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/modules/advanced_forum/advanced_forum.module', 'advanced_forum', 'module', '', 1, 0, 0, 5004, 10, 'a:9:{s:4:"name";s:14:"Advanced Forum";s:11:"description";s:58:"Enables the look and feel of other popular forum software.";s:12:"dependencies";a:2:{i:0;s:5:"forum";i:1;s:11:"author_pane";}s:4:"core";s:3:"6.x";s:7:"version";s:7:"6.x-1.3";s:7:"project";s:14:"advanced_forum";s:9:"datestamp";s:10:"1336777549";s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('modules/help/help.module', 'help', 'module', 'Manages the display of online help.', 1, 0, 0, 0, 0, 'a:10:{s:4:"name";s:4:"Help";s:11:"description";s:35:"Manages the display of online help.";s:7:"package";s:15:"Core - optional";s:7:"version";s:4:"6.38";s:4:"core";s:3:"6.x";s:7:"project";s:6:"drupal";s:9:"datestamp";s:10:"1456343372";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/modules/mischungxl/mischungxl.module', 'mischungxl', 'module', 'provides a new node type called mischungxl', 1, 0, 0, 0, 0, 'a:8:{s:4:"name";s:10:"mischungxl";s:11:"description";s:31:"mischungxl module of dj-junkies";s:4:"core";s:3:"6.x";s:12:"dependencies";a:2:{i:0;s:8:"taxonomy";i:1;s:7:"comment";}s:7:"package";s:5:"Audio";s:10:"dependents";a:0:{}s:7:"version";N;s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('themes/bluemarine/bluemarine.info', 'bluemarine', 'theme', 'themes/engines/phptemplate/phptemplate.engine', 1, 0, 0, -1, 0, 'a:13:{s:4:"name";s:10:"Bluemarine";s:11:"description";s:66:"Table-based multi-column theme with a marine and ash color scheme.";s:7:"version";s:4:"6.38";s:4:"core";s:3:"6.x";s:6:"engine";s:11:"phptemplate";s:7:"project";s:6:"drupal";s:9:"datestamp";s:10:"1456343372";s:7:"regions";a:5:{s:4:"left";s:12:"Left sidebar";s:5:"right";s:13:"Right sidebar";s:7:"content";s:7:"Content";s:6:"header";s:6:"Header";s:6:"footer";s:6:"Footer";}s:8:"features";a:10:{i:0;s:20:"comment_user_picture";i:1;s:7:"favicon";i:2;s:7:"mission";i:3;s:4:"logo";i:4;s:4:"name";i:5;s:17:"node_user_picture";i:6;s:6:"search";i:7;s:6:"slogan";i:8;s:13:"primary_links";i:9;s:15:"secondary_links";}s:11:"stylesheets";a:1:{s:3:"all";a:1:{s:9:"style.css";s:27:"themes/bluemarine/style.css";}}s:7:"scripts";a:1:{s:9:"script.js";s:27:"themes/bluemarine/script.js";}s:10:"screenshot";s:32:"themes/bluemarine/screenshot.png";s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('themes/garland/garland.info', 'garland', 'theme', 'themes/engines/phptemplate/phptemplate.engine', 1, 0, 0, -1, 0, 'a:13:{s:4:"name";s:7:"Garland";s:11:"description";s:66:"Tableless, recolorable, multi-column, fluid width theme (default).";s:7:"version";s:4:"6.38";s:4:"core";s:3:"6.x";s:6:"engine";s:11:"phptemplate";s:11:"stylesheets";a:2:{s:3:"all";a:1:{s:9:"style.css";s:24:"themes/garland/style.css";}s:5:"print";a:1:{s:9:"print.css";s:24:"themes/garland/print.css";}}s:7:"project";s:6:"drupal";s:9:"datestamp";s:10:"1456343372";s:7:"regions";a:5:{s:4:"left";s:12:"Left sidebar";s:5:"right";s:13:"Right sidebar";s:7:"content";s:7:"Content";s:6:"header";s:6:"Header";s:6:"footer";s:6:"Footer";}s:8:"features";a:10:{i:0;s:20:"comment_user_picture";i:1;s:7:"favicon";i:2;s:7:"mission";i:3;s:4:"logo";i:4;s:4:"name";i:5;s:17:"node_user_picture";i:6;s:6:"search";i:7;s:6:"slogan";i:8;s:13:"primary_links";i:9;s:15:"secondary_links";}s:7:"scripts";a:1:{s:9:"script.js";s:24:"themes/garland/script.js";}s:10:"screenshot";s:29:"themes/garland/screenshot.png";s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('modules/comment/comment.module', 'comment', 'module', 'Allows users to comment on and discuss published content.', 1, 0, 0, 6005, 0, 'a:10:{s:4:"name";s:7:"Comment";s:11:"description";s:57:"Allows users to comment on and discuss published content.";s:7:"package";s:15:"Core - optional";s:7:"version";s:4:"6.38";s:4:"core";s:3:"6.x";s:7:"project";s:6:"drupal";s:9:"datestamp";s:10:"1456343372";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/modules/token/token.module', 'token', 'module', '', 1, 0, 0, 1, 10, 'a:9:{s:4:"name";s:5:"Token";s:11:"description";s:79:"Provides a shared API for replacement of textual placeholders with actual data.";s:4:"core";s:3:"6.x";s:7:"version";s:8:"6.x-1.19";s:7:"project";s:5:"token";s:9:"datestamp";s:10:"1347470077";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/modules/autoload/autoload.module', 'autoload', 'module', '', 1, 0, 1, 6200, -100, 'a:9:{s:4:"name";s:8:"Autoload";s:11:"description";s:46:"Helper module to autoload classes under PHP 5.";s:3:"php";s:5:"5.1.2";s:4:"core";s:3:"6.x";s:7:"version";s:7:"6.x-2.1";s:7:"project";s:8:"autoload";s:9:"datestamp";s:10:"1303486914";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('modules/locale/locale.module', 'locale', 'module', 'Enables the translation of the user interface to languages other than English.', 1, 0, 0, 6007, 0, 'a:10:{s:4:"name";s:6:"Locale";s:11:"description";s:119:"Adds language handling functionality and enables the translation of the user interface to languages other than English.";s:7:"package";s:15:"Core - optional";s:7:"version";s:4:"6.38";s:4:"core";s:3:"6.x";s:7:"project";s:6:"drupal";s:9:"datestamp";s:10:"1456343372";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('modules/node/node.module', 'node', 'module', 'Allows content to be submitted to the site and displayed on pages.', 1, 0, 0, 0, 0, 'a:10:{s:4:"name";s:4:"Node";s:11:"description";s:66:"Allows content to be submitted to the site and displayed on pages.";s:7:"package";s:15:"Core - required";s:7:"version";s:4:"6.38";s:4:"core";s:3:"6.x";s:7:"project";s:6:"drupal";s:9:"datestamp";s:10:"1456343372";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/modules/ctools/ctools.module', 'ctools', 'module', '', 1, 0, 0, 6007, 0, 'a:10:{s:4:"name";s:11:"Chaos tools";s:11:"description";s:46:"A library of helpful tools by Merlin of Chaos.";s:4:"core";s:3:"6.x";s:7:"package";s:16:"Chaos tool suite";s:7:"version";s:8:"6.x-1.10";s:7:"project";s:6:"ctools";s:9:"datestamp";s:10:"1352927156";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/modules/devel/devel.module', 'devel', 'module', '', 1, 0, 1, 6003, 88, 'a:10:{s:4:"name";s:5:"Devel";s:11:"description";s:52:"Various blocks, pages, and functions for developers.";s:7:"package";s:11:"Development";s:12:"dependencies";a:1:{i:0;s:4:"menu";}s:4:"core";s:3:"6.x";s:7:"version";s:8:"6.x-1.27";s:7:"project";s:5:"devel";s:9:"datestamp";s:10:"1338940278";s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/modules/services/services.module', 'services', 'module', '', 1, 0, 0, 6304, 0, 'a:10:{s:4:"name";s:8:"Services";s:11:"description";s:41:"Provide an API for creating web services.";s:7:"package";s:8:"Services";s:4:"core";s:3:"6.x";s:3:"php";s:3:"5.x";s:12:"dependencies";a:1:{i:0;s:6:"ctools";}s:7:"version";s:7:"6.x-3.3";s:7:"project";s:8:"services";s:9:"datestamp";s:10:"1353015202";s:10:"dependents";a:0:{}}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('modules/menu/menu.module', 'menu', 'module', 'Allows administrators to customize the site navigation menu.', 1, 0, 0, 0, 0, 'a:10:{s:4:"name";s:4:"Menu";s:11:"description";s:60:"Allows administrators to customize the site navigation menu.";s:7:"package";s:15:"Core - optional";s:7:"version";s:4:"6.38";s:4:"core";s:3:"6.x";s:7:"project";s:6:"drupal";s:9:"datestamp";s:10:"1456343372";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/modules/path_redirect/path_redirect.module', 'path_redirect', 'module', '', 1, 0, 0, 6103, 0, 'a:12:{s:4:"name";s:13:"Path redirect";s:11:"description";s:39:"Redirect users from one URL to another.";s:4:"core";s:3:"6.x";s:8:"enhances";a:1:{i:0;s:8:"pathauto";}s:8:"suggests";a:1:{i:0;s:15:"global_redirect";}s:10:"recommends";a:1:{i:0;s:8:"elements";}s:7:"version";s:11:"6.x-1.0-rc2";s:7:"project";s:13:"path_redirect";s:9:"datestamp";s:10:"1291583783";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('modules/php/php.module', 'php', 'module', '', 1, 0, 0, 0, 0, 'a:10:{s:4:"name";s:10:"PHP filter";s:11:"description";s:50:"Allows embedded PHP code/snippets to be evaluated.";s:7:"package";s:15:"Core - optional";s:7:"version";s:4:"6.38";s:4:"core";s:3:"6.x";s:7:"project";s:6:"drupal";s:9:"datestamp";s:10:"1456343372";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/modules/services_accept_origin/services_accept_origin.module', 'services_accept_origin', 'module', '', 1, 0, 0, 0, 0, 'a:10:{s:4:"name";s:13:"Accept Origin";s:11:"description";s:254:"Let''s you specify accepted origins for services requests. Useful if you want to allow cross domains XMLHttpRequests. Please note that this module does not actually hinder origins not whitelisted from accessing the content, that''s up to the browser to do.";s:4:"core";s:3:"6.x";s:7:"package";s:25:"Services - authentication";s:12:"dependencies";a:1:{i:0;s:8:"services";}s:7:"version";s:7:"6.x-1.0";s:7:"project";s:22:"services_accept_origin";s:9:"datestamp";s:10:"1304761316";s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('modules/system/system.module', 'system', 'module', 'Handles general site configuration for administrators.', 1, 0, 0, 6056, 0, 'a:10:{s:4:"name";s:6:"System";s:11:"description";s:54:"Handles general site configuration for administrators.";s:7:"package";s:15:"Core - required";s:7:"version";s:4:"6.38";s:4:"core";s:3:"6.x";s:7:"project";s:6:"drupal";s:9:"datestamp";s:10:"1456343372";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('modules/taxonomy/taxonomy.module', 'taxonomy', 'module', 'Enables the categorization of content.', 1, 0, 0, 0, 0, 'a:10:{s:4:"name";s:8:"Taxonomy";s:11:"description";s:38:"Enables the categorization of content.";s:7:"package";s:15:"Core - optional";s:7:"version";s:4:"6.38";s:4:"core";s:3:"6.x";s:7:"project";s:6:"drupal";s:9:"datestamp";s:10:"1456343372";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('modules/dblog/dblog.module', 'dblog', 'module', '', 1, 0, 0, 6000, 0, 'a:10:{s:4:"name";s:16:"Database logging";s:11:"description";s:47:"Logs and records system events to the database.";s:7:"package";s:15:"Core - optional";s:7:"version";s:4:"6.38";s:4:"core";s:3:"6.x";s:7:"project";s:6:"drupal";s:9:"datestamp";s:10:"1456343372";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/modules/imce_wysiwyg/imce_wysiwyg.module', 'imce_wysiwyg', 'module', '', 1, 0, 0, 0, 0, 'a:10:{s:4:"name";s:23:"IMCE Wysiwyg API bridge";s:11:"description";s:82:"Makes IMCE available as plugin for client-side editors integrated via Wysiwyg API.";s:7:"package";s:14:"User interface";s:4:"core";s:3:"6.x";s:12:"dependencies";a:2:{i:0;s:4:"imce";i:1;s:7:"wysiwyg";}s:7:"version";s:7:"6.x-1.1";s:7:"project";s:12:"imce_wysiwyg";s:9:"datestamp";s:10:"1268433606";s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/modules/libraries/libraries.module', 'libraries', 'module', '', 1, 0, 0, 0, 0, 'a:9:{s:4:"name";s:9:"Libraries";s:11:"description";s:64:"Allows version dependent and shared usage of external libraries.";s:4:"core";s:3:"6.x";s:7:"version";s:7:"6.x-1.0";s:7:"project";s:9:"libraries";s:9:"datestamp";s:10:"1296096157";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/modules/services/servers/rest_server/rest_server.module', 'rest_server', 'module', '', 1, 0, 0, 0, 0, 'a:10:{s:4:"name";s:11:"REST Server";s:11:"description";s:24:"Provides an REST server.";s:7:"package";s:18:"Services - servers";s:12:"dependencies";a:3:{i:0;s:8:"services";i:1;s:8:"autoload";i:2;s:9:"libraries";}s:4:"core";s:3:"6.x";s:7:"version";s:7:"6.x-3.3";s:7:"project";s:8:"services";s:9:"datestamp";s:10:"1353015202";s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('modules/filter/filter.module', 'filter', 'module', 'Handles the filtering of content in preparation for display.', 1, 0, 0, 0, 0, 'a:10:{s:4:"name";s:6:"Filter";s:11:"description";s:60:"Handles the filtering of content in preparation for display.";s:7:"package";s:15:"Core - required";s:7:"version";s:4:"6.38";s:4:"core";s:3:"6.x";s:7:"project";s:6:"drupal";s:9:"datestamp";s:10:"1456343372";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('modules/forum/forum.module', 'forum', 'module', 'Enables threaded discussions about general topics.', 1, 0, 0, 6000, 1, 'a:10:{s:4:"name";s:5:"Forum";s:11:"description";s:50:"Enables threaded discussions about general topics.";s:12:"dependencies";a:2:{i:0;s:8:"taxonomy";i:1;s:7:"comment";}s:7:"package";s:15:"Core - optional";s:7:"version";s:4:"6.38";s:4:"core";s:3:"6.x";s:7:"project";s:6:"drupal";s:9:"datestamp";s:10:"1456343372";s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/modules/imce/imce.module', 'imce', 'module', '', 1, 0, 0, 6201, 0, 'a:9:{s:4:"name";s:4:"IMCE";s:11:"description";s:82:"An image/file uploader and browser supporting personal directories and user quota.";s:4:"core";s:3:"6.x";s:7:"version";s:7:"6.x-2.3";s:7:"project";s:4:"imce";s:9:"datestamp";s:10:"1319104233";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/modules/nodevote/nodevote.module', 'nodevote', 'module', 'Allows users to vote on specific node types using various criteria', 1, 0, 0, 2, 0, 'a:10:{s:4:"name";s:8:"Nodevote";s:11:"description";s:30:"Allows users to vote on nodes.";s:7:"package";s:6:"Voting";s:4:"core";s:3:"6.x";s:7:"version";s:7:"6.x-1.0";s:7:"project";s:8:"nodevote";s:9:"datestamp";s:10:"1224090019";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('modules/update/update.module', 'update', 'module', '', 1, 0, 0, 6000, 0, 'a:10:{s:4:"name";s:13:"Update status";s:11:"description";s:88:"Checks the status of available updates for Drupal and your installed modules and themes.";s:7:"version";s:4:"6.38";s:7:"package";s:15:"Core - optional";s:4:"core";s:3:"6.x";s:7:"project";s:6:"drupal";s:9:"datestamp";s:10:"1456343372";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('modules/path/path.module', 'path', 'module', 'Allows users to rename URLs.', 1, 0, 0, 0, 0, 'a:10:{s:4:"name";s:4:"Path";s:11:"description";s:28:"Allows users to rename URLs.";s:7:"package";s:15:"Core - optional";s:7:"version";s:4:"6.38";s:4:"core";s:3:"6.x";s:7:"project";s:6:"drupal";s:9:"datestamp";s:10:"1456343372";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/modules/pathauto/pathauto.module', 'pathauto', 'module', '', 1, 0, 0, 7, 1, 'a:10:{s:4:"name";s:8:"Pathauto";s:11:"description";s:95:"Provides a mechanism for modules to automatically generate aliases for the content they manage.";s:12:"dependencies";a:2:{i:0;s:4:"path";i:1;s:5:"token";}s:4:"core";s:3:"6.x";s:10:"recommends";a:1:{i:0;s:13:"path_redirect";}s:7:"version";s:7:"6.x-1.6";s:7:"project";s:8:"pathauto";s:9:"datestamp";s:10:"1320076535";s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/modules/tokenauth/tokenauth.module', 'tokenauth', 'module', '', 1, 0, 1, 6107, -15, 'a:9:{s:4:"name";s:20:"Token authentication";s:11:"description";s:116:"Enable aggregators, feed readers and other simple clients to see private pages by providing an authentication token.";s:4:"core";s:3:"6.x";s:7:"version";s:7:"6.x-1.7";s:7:"project";s:9:"tokenauth";s:9:"datestamp";s:10:"1338963731";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('modules/user/user.module', 'user', 'module', 'Manages the user registration and login system.', 1, 0, 0, 0, 0, 'a:10:{s:4:"name";s:4:"User";s:11:"description";s:47:"Manages the user registration and login system.";s:7:"package";s:15:"Core - required";s:7:"version";s:4:"6.38";s:4:"core";s:3:"6.x";s:7:"project";s:6:"drupal";s:9:"datestamp";s:10:"1456343372";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');
INSERT INTO system (filename, name, type, owner, status, throttle, bootstrap, schema_version, weight, info) VALUES ('sites/all/modules/wysiwyg/wysiwyg.module', 'wysiwyg', 'module', '', 1, 0, 0, 6201, 0, 'a:10:{s:4:"name";s:7:"Wysiwyg";s:11:"description";s:55:"Allows users to edit contents with client-side editors.";s:7:"package";s:14:"User interface";s:4:"core";s:3:"6.x";s:7:"version";s:7:"6.x-2.4";s:7:"project";s:7:"wysiwyg";s:9:"datestamp";s:10:"1308450722";s:12:"dependencies";a:0:{}s:10:"dependents";a:0:{}s:3:"php";s:5:"4.3.5";}');

-- autoload_registry: Klassen-Registry des Moduls autoload (ohne sie fehlt RESTServer und die Legacy-API antwortet mit 500)
INSERT INTO autoload_registry (name, type, filename, module, weight) VALUES ('RESTServer', 'class', 'sites/all/modules/services/servers/rest_server/includes/RESTServer.inc', 'rest_server', 0);
INSERT INTO autoload_registry (name, type, filename, module, weight) VALUES ('RESTServerView', 'class', 'sites/all/modules/services/servers/rest_server/includes/rest_server.views.inc', 'rest_server', 0);
INSERT INTO autoload_registry (name, type, filename, module, weight) VALUES ('RESTServerViewBuiltIn', 'class', 'sites/all/modules/services/servers/rest_server/includes/rest_server.views.inc', 'rest_server', 0);
INSERT INTO autoload_registry (name, type, filename, module, weight) VALUES ('RssFormatView', 'class', 'sites/all/modules/services/servers/rest_server/formats/RssFormatView.inc', 'rest_server', 0);
INSERT INTO autoload_registry (name, type, filename, module, weight) VALUES ('ResourceFeedModel', 'interface', 'sites/all/modules/services/servers/rest_server/includes/models.inc', 'rest_server', 0);
INSERT INTO autoload_registry (name, type, filename, module, weight) VALUES ('ResourceFeedModelItem', 'interface', 'sites/all/modules/services/servers/rest_server/includes/models.inc', 'rest_server', 0);
INSERT INTO autoload_registry (name, type, filename, module, weight) VALUES ('ResourceTimeFeedModel', 'interface', 'sites/all/modules/services/servers/rest_server/includes/models.inc', 'rest_server', 0);
INSERT INTO autoload_registry (name, type, filename, module, weight) VALUES ('ResourceTimeFeedModelItem', 'interface', 'sites/all/modules/services/servers/rest_server/includes/models.inc', 'rest_server', 0);
INSERT INTO autoload_registry (name, type, filename, module, weight) VALUES ('NodeResourceFeedModel', 'class', 'sites/all/modules/services/servers/rest_server/includes/node_resource.models.inc', 'rest_server', 0);
INSERT INTO autoload_registry (name, type, filename, module, weight) VALUES ('NodeResourceFeedModelItem', 'class', 'sites/all/modules/services/servers/rest_server/includes/node_resource.models.inc', 'rest_server', 0);

-- role: Rollen wie live (rid 2 authenticated user, 7 m-admin, 9 mischungxl, 12 admin)
INSERT INTO role (rid, name) VALUES (1, 'anonymous user');
INSERT INTO role (rid, name) VALUES (2, 'authenticated user');
INSERT INTO role (rid, name) VALUES (7, 'm-admin');
INSERT INTO role (rid, name) VALUES (9, 'mischungxl');
INSERT INTO role (rid, name) VALUES (12, 'admin');
INSERT INTO role (rid, name) VALUES (13, 'mischungxl-score');

-- permission: Rechte je Rolle
INSERT INTO permission (pid, rid, perm, tid) VALUES (149, 1, 'access comments, access content, view nodevote, search content', 0);
INSERT INTO permission (pid, rid, perm, tid) VALUES (150, 2, 'access comments, access content, view nodevote, search content', 0);
INSERT INTO permission (pid, rid, perm, tid) VALUES (151, 7, 'administer blocks, use PHP for block visibility, access comments, administer comments, post comments, post comments without approval, access devel information, display source code, execute php code, switch users, administer filters, create forum topics, delete own forum topics, edit own forum topics, administer menu, access mischungxl, administer mischungxl, create mischungxl, edit own mischungxl, access content, create page content, delete own page content, edit any page content, edit own page content, revert revisions, view revisions, use nodevote, view nodevote, administer url aliases, create url aliases, administer pathauto, notify of path changes, search content, administer services, get a system variable, get any binary files, get own binary files, get taxonomy tree, perform unlimited index queries, save file information, set a system variable, access site reports, administer taxonomy, access tokenauth, administer tokenauth, access user profiles, administer permissions, administer users', 0);
INSERT INTO permission (pid, rid, perm, tid) VALUES (152, 9, 'access comments, post comments, post comments without approval, create forum topics, delete own forum topics, edit own forum topics, access mischungxl, create mischungxl, edit own mischungxl, access content, use nodevote, view nodevote, search content, access tokenauth', 0);
INSERT INTO permission (pid, rid, perm, tid) VALUES (153, 12, 'administer advanced forum, view forum statistics, administer blocks, use PHP for block visibility, access comments, administer comments, post comments, post comments without approval, access devel information, display source code, execute php code, switch users, administer filters, administer forums, create forum topics, delete any forum topic, delete own forum topics, edit any forum topic, edit own forum topics, administer imce(execute PHP), administer languages, translate interface, administer menu, access mischungxl, administer mischungxl, create mischungxl, edit own mischungxl, access content, administer content types, administer nodes, create page content, create story content, delete any page content, delete any story content, delete own page content, delete own story content, delete revisions, edit any page content, edit any story content, edit own page content, edit own story content, revert revisions, view revisions, use nodevote, view nodevote, administer url aliases, create url aliases, administer redirects, administer pathauto, notify of path changes, administer search, search content, use advanced search, administer services, get a system variable, get any binary files, get own binary files, get taxonomy tree, perform unlimited index queries, save file information, set a system variable, access administration pages, access site reports, administer actions, administer files, administer site configuration, select different theme, administer taxonomy, access tokenauth, administer tokenauth, access user profiles, administer permissions, administer users, change own username', 0);

-- filter_formats: Eingabeformate
INSERT INTO filter_formats (format, name, roles, cache) VALUES (1, 'Filtered HTML', ',1,2,', 1);
INSERT INTO filter_formats (format, name, roles, cache) VALUES (2, 'PHP code', '', 0);
INSERT INTO filter_formats (format, name, roles, cache) VALUES (3, 'Full HTML', ',1,2,7,9,8,', 1);

-- filters: Filter der Eingabeformate
INSERT INTO filters (fid, format, module, delta, weight) VALUES (1, 1, 'filter', 0, 0);
INSERT INTO filters (fid, format, module, delta, weight) VALUES (2, 1, 'filter', 1, 1);
INSERT INTO filters (fid, format, module, delta, weight) VALUES (3, 2, 'php', 0, 0);
INSERT INTO filters (fid, format, module, delta, weight) VALUES (8, 1, 'filter', 3, 10);
INSERT INTO filters (fid, format, module, delta, weight) VALUES (11, 3, 'filter', 3, 11);

-- node_type: Node-Typen (mischungxl = Set, mischungxlartist = Artist)
INSERT INTO node_type (type, name, module, description, help, has_title, title_label, has_body, body_label, min_word_count, custom, modified, locked, orig_type) VALUES ('page', 'Seite', 'node', 'Eine Seite kann für statischen Inhalt, wie z.B. eine Kontakt- oder Über uns-Seite benutzt werden.', '', 1, 'Titel', 1, 'Textkörper', 0, 1, 1, 0, 'page');
INSERT INTO node_type (type, name, module, description, help, has_title, title_label, has_body, body_label, min_word_count, custom, modified, locked, orig_type) VALUES ('mischungxlartist', 'MXL Artist', 'mischungxl_artist', 'an artist which can be assigned to an MXL Node', '', 1, 'Titel', 1, 'Textkörper', 0, 0, 1, 1, 'mischungxlartist');
INSERT INTO node_type (type, name, module, description, help, has_title, title_label, has_body, body_label, min_word_count, custom, modified, locked, orig_type) VALUES ('mischungxl', 'MXL Beitrag', 'mischungxl', 'an album or dj set with audio files', '', 1, 'Titel', 1, 'Textkörper', 0, 0, 0, 1, 'mischungxl');
INSERT INTO node_type (type, name, module, description, help, has_title, title_label, has_body, body_label, min_word_count, custom, modified, locked, orig_type) VALUES ('forum', 'Forenbeitrag', 'forum', 'Ein <em>Forenthema</em> ist der erste Eintrag einer neuen Diskussion in einem Forum.', '', 1, 'Betreff', 1, 'Textkörper', 0, 0, 0, 1, 'forum');

-- vocabulary: Vokabulare: 2 Genres, 10 Foren, 11 tags (set/album/single)
INSERT INTO vocabulary (vid, name, description, help, relations, hierarchy, multiple, required, tags, module, weight, language) VALUES (10, 'Foren', NULL, '', 0, 1, 0, 0, 0, 'forum', -10, '');
INSERT INTO vocabulary (vid, name, description, help, relations, hierarchy, multiple, required, tags, module, weight, language) VALUES (2, 'Genres', '', '', 1, 0, 1, 0, 0, 'taxonomy', 0, '');
INSERT INTO vocabulary (vid, name, description, help, relations, hierarchy, multiple, required, tags, module, weight, language) VALUES (11, 'tags', '', '', 1, 1, 1, 0, 0, 'taxonomy', 0, '');

-- vocabulary_node_types: Zuordnung Vokabular -> Node-Typ
INSERT INTO vocabulary_node_types (vid, type) VALUES (10, 'forum');
INSERT INTO vocabulary_node_types (vid, type) VALUES (2, 'mischungxlartist');
INSERT INTO vocabulary_node_types (vid, type) VALUES (2, 'mischungxl');
INSERT INTO vocabulary_node_types (vid, type) VALUES (11, 'mischungxl');

-- term_data: Terms der Vokabulare 2, 10, 11
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (161, 2, 'hard techno', '', 0);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (148, 2, 'ambient', '', 0);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (166, 2, 'hard trance', '', 0);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (29, 2, 'drum-and-bass', 'term for a genre of mischungxl (Drum And Bass)', 6);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (151, 2, 'dubstep', '', 7);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (17, 2, 'electro', 'term for a genre of mischungxl (Electronic)', 8);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (70, 2, 'fun', '', 9);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (139, 2, 'hip-hop', '', 10);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (20, 2, 'house', 'term for a genre of mischungxl (House)', 11);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (143, 2, 'klassik', '', 12);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (137, 2, 'metal', '', 13);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (82, 2, 'minimal', '', 14);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (140, 2, 'pop', '', 15);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (115, 2, 'progressive', '', 16);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (141, 2, 'punk', '', 17);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (131, 10, 'Entwicklung', 'Alle Themen die die Programmierung angehen', 0);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (132, 10, 'Android App', 'Alles was die im Moment Mandroid genannte App angehen', 0);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (133, 10, 'Webseite', 'Alles was die Internetseite betrifft', 0);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (134, 10, 'Bugs', 'Fehler die auffallen', 0);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (135, 10, 'Bugs', 'Fehler in der Internetseite', 0);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (136, 10, 'Feature- und Änderungswünsche', 'Falls jemandem etwas nicht gefällt oder er zusätzliche Features benötigt, gehört das hier rein.', 0);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (126, 2, 'reggae', '', 18);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (138, 2, 'rock', '', 19);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (142, 2, 'ska', '', 20);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (127, 2, 'soul', '', 21);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (118, 2, 'techno', '', 22);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (24, 2, 'trance', 'term for a genre of mischungxl (Trance)', 23);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (163, 2, 'melodic trance', '', 1);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (165, 2, 'tech trance', '', 2);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (164, 2, 'uplifting trance', '', 3);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (162, 2, 'vocal trance', '', 4);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (123, 2, 'deep house', '', 0);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (124, 11, 'radio', '', 1);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (144, 11, 'album', 'alle Alben....', 0);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (158, 2, 'minimal techno', '', 0);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (160, 2, 'dark progressive', '', 0);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (157, 2, 'jazz', '', 1);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (125, 2, '90er', '', 2);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (71, 2, 'chillout', '', 3);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (149, 2, 'club', '', 4);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (150, 2, 'dance', '', 5);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (155, 2, 'electro house', '', 1);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (152, 2, 'progressive house', '', 2);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (117, 2, 'tech-house', '', 3);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (156, 2, 'vocal house', '', 4);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (107, 2, '80er', '', 0);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (159, 2, 'progressive trance', '', 1);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (167, 11, 'set', '', 0);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (168, 11, 'single', '', 0);
INSERT INTO term_data (tid, vid, name, description, weight) VALUES (147, 2, 'lounge', '', 1);

-- term_hierarchy: Hierarchie der Terms
INSERT INTO term_hierarchy (tid, parent) VALUES (158, 82);
INSERT INTO term_hierarchy (tid, parent) VALUES (160, 115);
INSERT INTO term_hierarchy (tid, parent) VALUES (155, 20);
INSERT INTO term_hierarchy (tid, parent) VALUES (131, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (132, 131);
INSERT INTO term_hierarchy (tid, parent) VALUES (133, 131);
INSERT INTO term_hierarchy (tid, parent) VALUES (134, 132);
INSERT INTO term_hierarchy (tid, parent) VALUES (135, 133);
INSERT INTO term_hierarchy (tid, parent) VALUES (136, 132);
INSERT INTO term_hierarchy (tid, parent) VALUES (152, 20);
INSERT INTO term_hierarchy (tid, parent) VALUES (117, 20);
INSERT INTO term_hierarchy (tid, parent) VALUES (156, 20);
INSERT INTO term_hierarchy (tid, parent) VALUES (159, 115);
INSERT INTO term_hierarchy (tid, parent) VALUES (161, 118);
INSERT INTO term_hierarchy (tid, parent) VALUES (166, 24);
INSERT INTO term_hierarchy (tid, parent) VALUES (163, 24);
INSERT INTO term_hierarchy (tid, parent) VALUES (148, 71);
INSERT INTO term_hierarchy (tid, parent) VALUES (165, 24);
INSERT INTO term_hierarchy (tid, parent) VALUES (164, 24);
INSERT INTO term_hierarchy (tid, parent) VALUES (162, 24);
INSERT INTO term_hierarchy (tid, parent) VALUES (123, 20);
INSERT INTO term_hierarchy (tid, parent) VALUES (147, 71);
INSERT INTO term_hierarchy (tid, parent) VALUES (157, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (125, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (71, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (149, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (150, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (107, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (29, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (151, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (17, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (70, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (139, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (20, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (143, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (137, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (82, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (140, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (115, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (141, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (126, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (138, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (142, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (127, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (118, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (24, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (144, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (124, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (167, 0);
INSERT INTO term_hierarchy (tid, parent) VALUES (168, 0);

-- term_synonym: Genre-Synonyme
INSERT INTO term_synonym (tsid, tid, name) VALUES (5, 20, 'dance');
INSERT INTO term_synonym (tsid, tid, name) VALUES (6, 20, 'club');
INSERT INTO term_synonym (tsid, tid, name) VALUES (7, 20, 'disco');
INSERT INTO term_synonym (tsid, tid, name) VALUES (21, 71, 'chilled');
INSERT INTO term_synonym (tsid, tid, name) VALUES (22, 71, 'chill');
INSERT INTO term_synonym (tsid, tid, name) VALUES (23, 71, 'downtempo');
INSERT INTO term_synonym (tsid, tid, name) VALUES (24, 71, 'chilled');
INSERT INTO term_synonym (tsid, tid, name) VALUES (25, 147, 'bargrooves');
INSERT INTO term_synonym (tsid, tid, name) VALUES (26, 149, 'disco');
INSERT INTO term_synonym (tsid, tid, name) VALUES (27, 17, 'electronic');
INSERT INTO term_synonym (tsid, tid, name) VALUES (28, 17, 'electronica');
INSERT INTO term_synonym (tsid, tid, name) VALUES (29, 123, 'deep');

-- languages: Sprachen
INSERT INTO languages (language, name, native, direction, enabled, plurals, formula, domain, prefix, weight, javascript) VALUES ('en', 'English', 'English', 0, 1, 0, '', '', 'en', 0, '');
INSERT INTO languages (language, name, native, direction, enabled, plurals, formula, domain, prefix, weight, javascript) VALUES ('de', 'German', 'German', 0, 1, 2, '($n!=1)', '', 'de', 0, '');

-- menu_custom: Menüs (menu_router/menu_links baut Drupal beim ersten Aufruf selbst auf)
INSERT INTO menu_custom (menu_name, title, description) VALUES ('navigation', 'Navigation', 'The navigation menu is provided by Drupal and is the main interactive menu for any site. It is usually the only menu that contains personalized links for authenticated users, and is often not even visible to anonymous users.');
INSERT INTO menu_custom (menu_name, title, description) VALUES ('primary-links', 'Hauptmenü', 'Primary links are often used at the theme layer to show the major sections of a site. A typical representation for primary links would be tabs along the top.');
INSERT INTO menu_custom (menu_name, title, description) VALUES ('secondary-links', 'Secondary Menu', 'Secondary links are often used for pages like legal notices, contact details, and other secondary navigation items that play a lesser role than primary links.');
INSERT INTO menu_custom (menu_name, title, description) VALUES ('devel', 'Development', 'Development links.');

-- blocks: Blöcke des Themes manitoba
INSERT INTO blocks (bid, module, delta, theme, status, weight, region, custom, throttle, visibility, pages, title, cache) VALUES (152, 'menu', 'devel', 'manitoba', 1, -10, 'adminbar', 0, 0, 0, '', '', -1);
INSERT INTO blocks (bid, module, delta, theme, status, weight, region, custom, throttle, visibility, pages, title, cache) VALUES (138, 'menu', 'primary-links', 'manitoba', 1, -10, 'top_menu', 0, 0, 0, '', '', -1);
INSERT INTO blocks (bid, module, delta, theme, status, weight, region, custom, throttle, visibility, pages, title, cache) VALUES (137, 'menu', 'secondary-links', 'manitoba', 1, -10, 'banner_right_menu', 0, 0, 0, '', '', -1);
INSERT INTO blocks (bid, module, delta, theme, status, weight, region, custom, throttle, visibility, pages, title, cache) VALUES (147, 'user', '1', 'manitoba', 1, -10, 'right', 0, 0, 2, '<?php global $user; return (!$user->name=='''' && $_SERVER[''REQUEST_URI''] != ''/admin/reports/dblog''); ?>', '', -1);
INSERT INTO blocks (bid, module, delta, theme, status, weight, region, custom, throttle, visibility, pages, title, cache) VALUES (193, 'mischungxl', '1', 'manitoba', 1, -9, 'right', 0, 0, 2, '<?php return ($_SERVER[''REQUEST_URI''] != ''/admin/reports/dblog''); ?>', '', 1);
INSERT INTO blocks (bid, module, delta, theme, status, weight, region, custom, throttle, visibility, pages, title, cache) VALUES (153, 'mischungxl', '0', 'manitoba', 1, -8, 'right', 0, 0, 2, '<?php return ($_SERVER[''REQUEST_URI''] != ''/admin/reports/dblog''); ?>', '', 1);

-- actions: Standard-Actions
INSERT INTO actions (aid, type, callback, parameters, description) VALUES ('comment_unpublish_action', 'comment', 'comment_unpublish_action', '', 'Unpublish comment');
INSERT INTO actions (aid, type, callback, parameters, description) VALUES ('node_publish_action', 'node', 'node_publish_action', '', 'Publish post');
INSERT INTO actions (aid, type, callback, parameters, description) VALUES ('node_unpublish_action', 'node', 'node_unpublish_action', '', 'Unpublish post');
INSERT INTO actions (aid, type, callback, parameters, description) VALUES ('node_make_sticky_action', 'node', 'node_make_sticky_action', '', 'Make post sticky');
INSERT INTO actions (aid, type, callback, parameters, description) VALUES ('node_make_unsticky_action', 'node', 'node_make_unsticky_action', '', 'Make post unsticky');
INSERT INTO actions (aid, type, callback, parameters, description) VALUES ('node_promote_action', 'node', 'node_promote_action', '', 'Promote post to front page');
INSERT INTO actions (aid, type, callback, parameters, description) VALUES ('node_unpromote_action', 'node', 'node_unpromote_action', '', 'Remove post from front page');
INSERT INTO actions (aid, type, callback, parameters, description) VALUES ('node_save_action', 'node', 'node_save_action', '', 'Save post');
INSERT INTO actions (aid, type, callback, parameters, description) VALUES ('user_block_user_action', 'user', 'user_block_user_action', '', 'Block current user');
INSERT INTO actions (aid, type, callback, parameters, description) VALUES ('user_block_ip_action', 'user', 'user_block_ip_action', '', 'Ban IP address of current user');
INSERT INTO actions (aid, type, callback, parameters, description) VALUES ('comment_publish_action', 'comment', 'comment_publish_action', '', 'Publish comment');

-- node_access: globale Zugriffszeile (kein Modul vergibt Node-Grants)
INSERT INTO node_access (nid, gid, realm, grant_view, grant_update, grant_delete) VALUES (0, 0, 'all', 1, 0, 0);

-- services_endpoint: REST-Endpunkt js-api der Legacy-API
INSERT INTO services_endpoint (eid, name, server, path, authentication, server_settings, resources, debug) VALUES (1, 'mischungxl', 'rest_server', 'js-api', 'a:2:{s:8:"services";a:0:{}s:22:"services_accept_origin";a:2:{s:9:"whitelist";s:1:"*";s:16:"no_origin_policy";i:0;}}', '\x613a313a7b733a31313a22726573745f736572766572223b613a323a7b733a31303a22666f726d617474657273223b613a373a7b733a373a2262656e636f6465223b623a313b733a343a226a736f6e223b623a313b733a353a226a736f6e70223b623a313b733a333a22706870223b623a313b733a333a22727373223b623a313b733a333a22786d6c223b623a313b733a343a2279616d6c223b623a313b7d733a373a2270617273657273223b613a353a7b733a31363a226170706c69636174696f6e2f6a736f6e223b623a313b733a33303a226170706c69636174696f6e2f766e642e7068702e73657269616c697a6564223b623a313b733a33333a226170706c69636174696f6e2f782d7777772d666f726d2d75726c656e636f646564223b623a313b733a31383a226170706c69636174696f6e2f782d79616d6c223b623a313b733a31393a226d756c7469706172742f666f726d2d64617461223b623a313b7d7d7d', 'a:7:{s:10:"mischungxl";a:2:{s:10:"operations";a:3:{s:8:"retrieve";a:1:{s:7:"enabled";i:1;}s:6:"delete";a:1:{s:7:"enabled";i:1;}s:5:"index";a:1:{s:7:"enabled";i:1;}}s:7:"actions";a:18:{s:7:"connect";a:1:{s:7:"enabled";i:1;}s:4:"vote";a:1:{s:7:"enabled";i:1;}s:10:"playinform";a:1:{s:7:"enabled";i:1;}s:3:"djs";a:1:{s:7:"enabled";i:1;}s:12:"modifiedsets";a:1:{s:7:"enabled";i:1;}s:7:"history";a:1:{s:7:"enabled";i:1;}s:14:"modifiedscores";a:1:{s:7:"enabled";i:1;}s:15:"modifiedartists";a:1:{s:7:"enabled";i:1;}s:10:"disableset";a:1:{s:7:"enabled";i:1;}s:11:"addbookmark";a:1:{s:7:"enabled";i:1;}s:11:"delbookmark";a:1:{s:7:"enabled";i:1;}s:11:"filtercheck";a:1:{s:7:"enabled";i:1;}s:10:"editfilter";a:1:{s:7:"enabled";i:1;}s:12:"deletefilter";a:1:{s:7:"enabled";i:1;}s:10:"getfilters";a:1:{s:7:"enabled";i:1;}s:8:"editnode";a:1:{s:7:"enabled";i:1;}s:8:"getnodes";a:1:{s:7:"enabled";i:1;}s:10:"artistinfo";a:1:{s:7:"enabled";i:1;}}}s:7:"comment";a:1:{s:10:"operations";a:4:{s:6:"create";a:1:{s:7:"enabled";i:1;}s:8:"retrieve";a:1:{s:7:"enabled";i:1;}s:6:"delete";a:1:{s:7:"enabled";i:1;}s:5:"index";a:1:{s:7:"enabled";i:1;}}}s:4:"node";a:1:{s:10:"operations";a:3:{s:8:"retrieve";a:1:{s:7:"enabled";i:1;}s:6:"create";a:1:{s:7:"enabled";i:1;}s:6:"update";a:1:{s:7:"enabled";i:1;}}}s:6:"system";a:1:{s:7:"actions";a:1:{s:7:"connect";a:1:{s:7:"enabled";i:1;}}}s:13:"taxonomy_term";a:1:{s:10:"operations";a:2:{s:8:"retrieve";a:1:{s:7:"enabled";i:1;}s:5:"index";a:1:{s:7:"enabled";i:1;}}}s:19:"taxonomy_vocabulary";a:2:{s:10:"operations";a:2:{s:8:"retrieve";a:1:{s:7:"enabled";i:1;}s:5:"index";a:1:{s:7:"enabled";i:1;}}s:7:"actions";a:1:{s:7:"getTree";a:1:{s:7:"enabled";i:1;}}}s:4:"user";a:2:{s:10:"operations";a:2:{s:8:"retrieve";a:1:{s:7:"enabled";i:1;}s:5:"index";a:1:{s:7:"enabled";i:1;}}s:7:"actions";a:2:{s:5:"login";a:1:{s:7:"enabled";i:1;}s:6:"logout";a:1:{s:7:"enabled";i:1;}}}}', 0);
-- variable: nur, was Drupal und das Modul brauchen; keine Schlüssel, Mails oder
-- Semaphoren. menu_masks fehlt bewusst: Drupal baut menu_router dann selbst auf.
INSERT INTO variable (name, value) VALUES
    -- Drupal-Kern
    ('install_task', 's:4:"done";'),
    ('theme_default', 's:8:"manitoba";'),
    ('site_name', 's:18:"Electrobox (lokal)";'),
    ('site_frontpage', 's:4:"node";'),
    ('anonymous', 's:4:"Gast";'),
    ('clean_url', 's:1:"1";'),
    ('cache', 's:1:"0";'),
    ('block_cache', 's:1:"0";'),
    ('page_compression', 's:1:"0";'),
    ('preprocess_css', 'i:0;'),
    ('preprocess_js', 'i:0;'),
    ('error_level', 's:1:"1";'),
    ('filter_default_format', 's:1:"3";'),
    ('file_directory_path', 's:8:"../files";'),
    ('file_directory_temp', 's:12:"/var/www/tmp";'),
    ('user_register', 's:1:"0";'),
    ('user_pictures', 's:1:"0";'),
    ('date_default_timezone', 's:4:"3600";'),
    ('configurable_timezones', 's:1:"0";'),
    ('language_count', 's:1:"2";'),
    ('language_default', 'O:8:"stdClass":11:{s:8:"language";s:2:"de";s:4:"name";s:6:"German";s:6:"native";s:6:"German";s:9:"direction";s:1:"0";s:7:"enabled";s:1:"1";s:7:"plurals";s:1:"2";s:7:"formula";s:7:"($n!=1)";s:6:"domain";s:0:"";s:6:"prefix";s:2:"de";s:6:"weight";s:1:"0";s:10:"javascript";s:0:"";}'),
    ('dblog_row_limit', 's:5:"10000";'),
    -- Node-Typen und Kommentare (Sets: Kommentare lesen/schreiben, Artists: aus)
    ('node_options_mischungxl', 'a:1:{i:0;s:6:"status";}'),
    ('node_options_mischungxlartist', 'a:1:{i:0;s:6:"status";}'),
    ('comment_mischungxl', 's:1:"2";'),
    ('comment_mischungxlartist', 's:1:"0";'),
    ('language_content_type_mischungxlartist', 's:1:"0";'),
    ('forum_nav_vocabulary', 's:2:"10";'),
    ('forum_containers', 'a:1:{i:0;s:3:"131";}'),
    -- nodevote (Votes)
    ('nodevote_type_mischungxl', 'i:1;'),
    ('nodevote_change_vote', 'i:1;'),
    ('nodevote_vote_own_node', 'i:1;'),
    ('nodevote_result_voted', 'i:0;'),
    ('nodevote_daily_threshold', 's:3:"250";'),
    -- tokenauth (Token gilt für die Legacy-API und Downloads)
    ('tokenauth_length', 's:2:"10";'),
    ('tokenauth_pages', E's:47:"rss.xml\r\n*/feed\r\n*/opml\r\nmischungxl/*\r\njs-api/*";'),
    -- pathauto / path_redirect (Muster wie live)
    ('pathauto_node_mischungxl_pattern', 's:21:"mischungxl/[settitle]";'),
    ('pathauto_update_action', 's:1:"2";'),
    ('pathauto_separator', 's:1:"-";'),
    ('pathauto_case', 's:1:"1";'),
    ('pathauto_max_length', 's:3:"100";'),
    ('pathauto_max_component_length', 's:3:"100";'),
    ('pathauto_reduce_ascii', 'i:1;'),
    ('pathauto_transliterate', 'b:0;'),
    ('path_redirect_auto_redirect', 'i:1;'),
    ('path_redirect_purge_inactive', 's:1:"0";'),
    ('path_redirect_default_status', 's:3:"301";'),
    ('services_use_content_permissions', 'i:0;'),
    -- mischungxl-Modul (MxlSettings wirft ohne die Vokabular-Variablen eine Exception)
    ('systemtype', 's:3:"dev";'),
    ('mischungxl_tax_vocabulary', 's:1:"2";'),
    ('mischungxl_artist_tax_vocabulary', 's:2:"11";'),
    ('drupal_root_url', 's:21:"http://localhost:8080";'),
    ('mischungxl_maxspace', 's:4:"5000";'),
    ('mischungxl_mp3dir', 's:38:"sites/default/storage/mischungxl/nodes";'),
    ('mischungxl_preview_updatednode', 'b:0;');

-- =============================================================================
-- Teil B: Fachdaten
-- =============================================================================

-- ---------------------------------------------------------------------------
-- B1. Nutzer, Rollen, Tokens
-- ---------------------------------------------------------------------------
INSERT INTO users (uid, name, pass, mail, mode, sort, threshold, theme, signature, created, access, login, status, timezone, language, picture, init, data, signature_format) VALUES
    (0, '', '', '', 0, 0, 0, '', '', 0, 0, 0, 0, NULL, '', '', '', NULL, 0),
    (1, 'admin', '9f827e4d673891a1e05fc41b76fe4925', 'admin@example.org', 0, 0, 0, '', '', 1788256800, 1793473200, 1793473200, 1, '3600', 'de', '', 'admin@example.org', 'a:0:{}', 0),
    (2, 'nutzer', '39cee2c0c2a642a1da873cf482ec00d7', 'nutzer@example.org', 0, 0, 0, '', '', 1788256800, 1793473200, 1793473200, 1, '3600', 'de', '', 'nutzer@example.org', 'a:0:{}', 0),
    (3, 'uploader', '43055c4e40c6f7f75f9bc9742bdca864', 'uploader@example.org', 0, 0, 0, '', '', 1788256800, 1793473200, 1793473200, 1, '3600', 'de', '', 'uploader@example.org', 'a:0:{}', 0),
    (4, 'madmin', '4d7d82720de8f58022fb1ae0c2a0d5fc', 'madmin@example.org', 0, 0, 0, '', '', 1788256800, 1793473200, 1793473200, 1, '3600', 'de', '', 'madmin@example.org', 'a:0:{}', 0),
    (5, 'rssdl', '51ecef2a8fc20413ee7c0f8b04a596e4', 'rssdl@example.org', 0, 0, 0, '', '', 1788256800, 1793473200, 1793473200, 1, '3600', 'de', '', 'rssdl@example.org', 'a:0:{}', 0);

INSERT INTO users_roles (uid, rid) VALUES
    (1, 7),
    (1, 9),
    (1, 12),
    (2, 9),
    (3, 9),
    (4, 7),
    (4, 9),
    (5, 7),
    (5, 9);

INSERT INTO tokenauth_tokens (uid, token) VALUES
    (1, 'devtokenadmin'),
    (2, 'devtokennutzer'),
    (3, 'devtokenuploader'),
    (4, 'devtokenmadmin'),
    (5, 'devtokenrssdl');

-- ---------------------------------------------------------------------------
-- B2. Artists (node-Typ mischungxlartist)
-- ---------------------------------------------------------------------------
INSERT INTO node (nid, vid, type, language, title, uid, status, created, changed, comment, promote, moderate, sticky, tnid, translate) VALUES
    (1001, 1001, 'mischungxlartist', 'de', 'nova kestrel', 1, 1, 1789459200, 1789462800, 0, 0, 0, 0, 0, 0),
    (1002, 1002, 'mischungxlartist', 'de', 'marlo venn', 1, 1, 1789459200, 1789462800, 0, 0, 0, 0, 0, 0),
    (1003, 1003, 'mischungxlartist', 'de', 'halden frost', 1, 1, 1789459200, 1789462800, 0, 0, 0, 0, 0, 0),
    (1004, 1004, 'mischungxlartist', 'de', 'ilka sommer', 1, 1, 1789459200, 1789462800, 0, 0, 0, 0, 0, 0),
    (1005, 1005, 'mischungxlartist', 'de', 'tide machine', 1, 1, 1789459200, 1789462800, 0, 0, 0, 0, 0, 0),
    (1006, 1006, 'mischungxlartist', 'de', 'quarzwerk', 1, 1, 1789459200, 1789462800, 0, 0, 0, 0, 0, 0),
    (1007, 1007, 'mischungxlartist', 'de', 'oskar brandt', 1, 1, 1789459200, 1789462800, 0, 0, 0, 0, 0, 0),
    (1008, 1008, 'mischungxlartist', 'de', 'velvet orbit', 1, 1, 1789459200, 1789462800, 0, 0, 0, 0, 0, 0),
    (1009, 1009, 'mischungxlartist', 'de', 'mira solenne', 1, 1, 1789459200, 1789462800, 0, 0, 0, 0, 0, 0),
    (1010, 1010, 'mischungxlartist', 'de', 'radio edit', 1, 1, 1789459200, 1789462800, 0, 0, 0, 0, 0, 0);

INSERT INTO mischungxl_artist_nodes (nid, name, aliases, country, lastfm_artistinfo, lastfm_artistname, lastfm_artistinfo_timestamp, djid, artisttype, lastfm_errorcount, lastfm_nexttry, lastfm_errors, lastfm_img_local) VALUES
    (1001, 'nova kestrel', '{"dj nova"}', 'de', '{"name":"Nova Kestrel","url":"https://www.last.fm/music/Nova+Kestrel","image":[{"size":"mega","#text":"http://localhost:8080/artist/1001/1000x1000-000000-80-0-0.jpg"},{"size":"extralarge","#text":"http://localhost:8080/artist/1001/500x500-000000-80-0-0.jpg"},{"size":"large","#text":"http://localhost:8080/artist/1001/250x250-000000-80-0-0.jpg"},{"size":"small","#text":"http://localhost:8080/artist/1001/56x56-000000-80-0-0.jpg"}],"bio":{"summary":"Fiktiver Artist Nova Kestrel aus dem Seed-Datensatz.","content":"Fiktiver Artist Nova Kestrel aus dem Seed-Datensatz."}}', 'Nova Kestrel', 1789462800, 1, 'normal', 0, 2000000000, '{}', true),
    (1002, 'marlo venn', '{}', 'nl', '{"name":"Marlo Venn","url":"https://www.last.fm/music/Marlo+Venn","image":[{"size":"mega","#text":"http://localhost:8080/artist/1002/1000x1000-000000-80-0-0.jpg"},{"size":"extralarge","#text":"http://localhost:8080/artist/1002/500x500-000000-80-0-0.jpg"},{"size":"large","#text":"http://localhost:8080/artist/1002/250x250-000000-80-0-0.jpg"},{"size":"small","#text":"http://localhost:8080/artist/1002/56x56-000000-80-0-0.jpg"}],"bio":{"summary":"Fiktiver Artist Marlo Venn aus dem Seed-Datensatz.","content":"Fiktiver Artist Marlo Venn aus dem Seed-Datensatz."}}', 'Marlo Venn', 1789462800, 2, 'normal', 0, 2000000000, '{}', true),
    (1003, 'halden frost', '{}', 'uk', '{"name":"Halden Frost","url":"https://www.last.fm/music/Halden+Frost","image":[{"size":"mega","#text":"http://localhost:8080/artist/1003/1000x1000-000000-80-0-0.jpg"},{"size":"extralarge","#text":"http://localhost:8080/artist/1003/500x500-000000-80-0-0.jpg"},{"size":"large","#text":"http://localhost:8080/artist/1003/250x250-000000-80-0-0.jpg"},{"size":"small","#text":"http://localhost:8080/artist/1003/56x56-000000-80-0-0.jpg"}],"bio":{"summary":"Fiktiver Artist Halden Frost aus dem Seed-Datensatz.","content":"Fiktiver Artist Halden Frost aus dem Seed-Datensatz."}}', 'Halden Frost', 1789462800, 3, 'normal', 0, 2000000000, '{}', true),
    (1004, 'ilka sommer', '{}', 'de', '{"name":"Ilka Sommer","url":"https://www.last.fm/music/Ilka+Sommer","image":[],"bio":{"summary":"Fiktiver Artist Ilka Sommer aus dem Seed-Datensatz.","content":"Fiktiver Artist Ilka Sommer aus dem Seed-Datensatz."}}', 'Ilka Sommer', 1789462800, 4, 'normal', 0, 2000000000, '{}', false),
    (1005, 'tide machine', '{}', 'uk', '{"name":"Tide Machine","url":"https://www.last.fm/music/Tide+Machine","image":[],"bio":{"summary":"Fiktiver Artist Tide Machine aus dem Seed-Datensatz.","content":"Fiktiver Artist Tide Machine aus dem Seed-Datensatz."}}', 'Tide Machine', 1789462800, 5, 'normal', 0, 2000000000, '{}', false),
    (1006, 'quarzwerk', '{}', 'de', '{"name":"Quarzwerk","url":"https://www.last.fm/music/Quarzwerk","image":[],"bio":{"summary":"Fiktiver Artist Quarzwerk aus dem Seed-Datensatz.","content":"Fiktiver Artist Quarzwerk aus dem Seed-Datensatz."}}', 'Quarzwerk', 1789462800, 6, 'normal', 0, 2000000000, '{}', false),
    (1007, 'oskar brandt', '{}', 'at', '{"name":"Oskar Brandt","url":"https://www.last.fm/music/Oskar+Brandt","image":[],"bio":{"summary":"Fiktiver Artist Oskar Brandt aus dem Seed-Datensatz.","content":"Fiktiver Artist Oskar Brandt aus dem Seed-Datensatz."}}', 'Oskar Brandt', 1789462800, 7, 'normal', 0, 2000000000, '{}', false),
    (1008, 'velvet orbit', '{}', 'se', '{"name":"Velvet Orbit","url":"https://www.last.fm/music/Velvet+Orbit","image":[{"size":"mega","#text":"http://localhost:8080/artist/1008/1000x1000-000000-80-0-0.jpg"},{"size":"extralarge","#text":"http://localhost:8080/artist/1008/500x500-000000-80-0-0.jpg"},{"size":"large","#text":"http://localhost:8080/artist/1008/250x250-000000-80-0-0.jpg"},{"size":"small","#text":"http://localhost:8080/artist/1008/56x56-000000-80-0-0.jpg"}],"bio":{"summary":"Fiktiver Artist Velvet Orbit aus dem Seed-Datensatz.","content":"Fiktiver Artist Velvet Orbit aus dem Seed-Datensatz."}}', 'Velvet Orbit', 1789462800, 8, 'normal', 0, 2000000000, '{}', true),
    (1009, 'mira solenne', '{}', 'fr', '{"name":"Mira Solenne","url":"https://www.last.fm/music/Mira+Solenne","image":[],"bio":{"summary":"Fiktiver Artist Mira Solenne aus dem Seed-Datensatz.","content":"Fiktiver Artist Mira Solenne aus dem Seed-Datensatz."}}', 'Mira Solenne', 1789462800, 9, 'normal', 0, 2000000000, '{}', false),
    (1010, 'radio edit', '{}', NULL, '', '', NULL, 10, 'blacklisted', 0, 2000000000, '{}', false);

-- Genres der Artists (Vokabular 2); term_node.vid = node.vid
INSERT INTO term_node (nid, vid, tid) VALUES
    (1001, 1001, 20),
    (1001, 1001, 123),
    (1002, 1002, 118),
    (1002, 1002, 158),
    (1003, 1003, 24),
    (1003, 1003, 159),
    (1004, 1004, 117),
    (1004, 1004, 20),
    (1005, 1005, 29),
    (1006, 1006, 118),
    (1007, 1007, 152),
    (1007, 1007, 115),
    (1008, 1008, 71),
    (1008, 1008, 148),
    (1009, 1009, 17);

-- Ähnliche Artists; 'radio edit' hängt als ähnlicher Artist an 'mira solenne' und übersteht so die Artist-Bereinigung
INSERT INTO mischungxl_term_artist_artist (nid_src, nid_dst, match, last_update) VALUES
    (1001, 1004, 0.81, 1789462800),
    (1004, 1001, 0.81, 1789462800),
    (1002, 1006, 0.66, 1789462800),
    (1006, 1002, 0.66, 1789462800),
    (1003, 1007, 0.42, 1789462800),
    (1009, 1010, 0.12, 1789462800);

-- ---------------------------------------------------------------------------
-- B3. Sets (node-Typ mischungxl)
-- ---------------------------------------------------------------------------
INSERT INTO node (nid, vid, type, language, title, uid, status, created, changed, comment, promote, moderate, sticky, tnid, translate) VALUES
    (2001, 2001, 'mischungxl', 'de', 'nova kestrel - deep session 041', 5, 1, 1790827800, 1790827920, 2, 0, 0, 0, 0, 0),
    (2002, 2002, 'mischungxl', 'de', 'marlo venn - kellerfunk podcast 112', 5, 1, 1790914200, 1790914320, 2, 0, 0, 0, 0, 0),
    (2003, 2003, 'mischungxl', 'de', 'halden frost - northern lights radio 203', 5, 1, 1791000600, 1791000720, 2, 0, 0, 0, 0, 0),
    (2004, 2004, 'mischungxl', 'de', 'ilka sommer b2b nova kestrel - hafenfest live', 5, 1, 1791087000, 1791087120, 2, 0, 0, 0, 0, 0),
    (2005, 2005, 'mischungxl', 'de', 'quarzwerk - fabrikhalle mix teil 1 und 2', 5, 1, 1791173400, 1791173520, 2, 0, 0, 0, 0, 0),
    (2006, 2006, 'mischungxl', 'de', 'oskar brandt - horizonte 077', 5, 1, 1791259800, 1791259920, 2, 0, 0, 0, 0, 0),
    (2007, 2007, 'mischungxl', 'de', 'velvet orbit - slow motion sunday 015', 5, 1, 1791346200, 1791346320, 2, 0, 0, 0, 0, 0),
    (2008, 2008, 'mischungxl', 'de', 'mira solenne - circuit breaker 009 (radio edit)', 5, 1, 1791432600, 1791432720, 2, 0, 0, 0, 0, 0),
    (2009, 2009, 'mischungxl', 'de', 'tide machine - bassline bulletin 058', 5, 1, 1791519000, 1791519120, 2, 0, 0, 0, 0, 0),
    (2010, 2010, 'mischungxl', 'de', 'velvet orbit - driftwood', 5, 1, 1791605400, 1791605520, 2, 0, 0, 0, 0, 0),
    (2011, 2011, 'mischungxl', 'de', 'halden frost - northern lights radio 204', 5, 1, 1791691800, 1791691920, 2, 0, 0, 0, 0, 0),
    (2012, 2012, 'mischungxl', 'de', 'marlo venn - kellerfunk podcast 113', 5, 1, 1791778200, 1791778320, 2, 0, 0, 0, 0, 0),
    (2013, 2013, 'mischungxl', 'de', 'ilka sommer - sommerterrasse mix', 3, 1, 1791912600, 1791912720, 2, 0, 0, 0, 0, 0),
    (2014, 2014, 'mischungxl', 'de', 'tide machine - jungle garage session', 3, 1, 1791999000, 1791999120, 2, 0, 0, 0, 0, 0),
    (2015, 2015, 'mischungxl', 'de', 'nova kestrel und marlo venn - wohnzimmer recording', 3, 1, 1792085400, 1792085520, 2, 0, 0, 0, 0, 0),
    (2016, 2016, 'mischungxl', 'de', 'oskar brandt - sonnenaufgang am deich', 3, 1, 1792171800, 1792171920, 2, 0, 0, 0, 0, 0),
    (2017, 2017, 'mischungxl', 'de', 'warm up mix vom sommerfest', 3, 1, 1792258200, 1792258320, 2, 0, 0, 0, 0, 0),
    (2018, 2018, 'mischungxl', 'de', 'quarzwerk - clubnacht mitschnitt', 4, 1, 1792350000, 1792350120, 2, 0, 0, 0, 0, 0),
    (2019, 2019, 'mischungxl', 'de', 'mira solenne - circuit breaker 010', 5, 1, 1792383000, 1792383000, 2, 0, 0, 0, 0, 0),
    (2020, 2020, 'mischungxl', 'de', 'tide machine - bassline bulletin 057', 5, 0, 1790309400, 1790309520, 2, 0, 0, 0, 0, 0);

-- need_update = false: Drupals Minuten-Cron (mxl-cron2m) soll die Seed-Sets nicht neu aufbereiten
INSERT INTO mischungxl_nodes (nid, setcreated, dj, fulltitle, tagged, taxonomy_by_dj, source, mxltype, artistnids, need_update, artistdetection_disabled, replacetitle) VALUES
    (2001, 1790805600, NULL, 'Nova Kestrel - Deep Session 041', false, true, '', 'rss', '{1001}', false, 0, '${1001} - deep session 041'),
    (2002, 1790892000, NULL, 'Marlo Venn - Kellerfunk Podcast 112', false, true, '', 'rss', '{1002}', false, 0, '${1002} - kellerfunk podcast 112'),
    (2003, 1790978400, NULL, 'Halden Frost - Northern Lights Radio 203', false, true, '', 'rss', '{1003}', false, 0, '${1003} - northern lights radio 203'),
    (2004, 1791064800, NULL, 'Ilka Sommer b2b Nova Kestrel - Hafenfest Live', false, true, '', 'rss', '{1001,1004}', false, 0, '${1004} b2b ${1001} - hafenfest live'),
    (2005, 1791151200, NULL, 'Quarzwerk - Fabrikhalle Mix Teil 1 und 2', false, true, '', 'rss', '{1006}', false, 0, '${1006} - fabrikhalle mix teil 1 und 2'),
    (2006, 1791237600, NULL, 'Oskar Brandt - Horizonte 077', false, true, '', 'rss', '{1007}', false, 0, '${1007} - horizonte 077'),
    (2007, 1791324000, NULL, 'Velvet Orbit - Slow Motion Sunday 015', false, true, '', 'rss', '{1008}', false, 0, '${1008} - slow motion sunday 015'),
    (2008, 1791410400, NULL, 'Mira Solenne - Circuit Breaker 009 (Radio Edit)', false, true, '', 'rss', '{1009}', false, 0, '${1009} - circuit breaker 009 (radio edit)'),
    (2009, 1791496800, NULL, 'Tide Machine - Bassline Bulletin 058', false, true, '', 'rss', '{1005}', false, 0, '${1005} - bassline bulletin 058'),
    (2010, 1791583200, NULL, 'Velvet Orbit - Driftwood', false, true, '', 'rss', '{1008}', false, 0, '${1008} - driftwood'),
    (2011, 1791669600, NULL, 'Halden Frost - Northern Lights Radio 204', false, true, '', 'rss', '{1003}', false, 0, '${1003} - northern lights radio 204'),
    (2012, 1791756000, NULL, 'Marlo Venn - Kellerfunk Podcast 113', false, true, '', 'rss', '{1002}', false, 0, '${1002} - kellerfunk podcast 113'),
    (2013, 1791842400, NULL, 'Ilka Sommer - Sommerterrasse Mix', false, true, '', 'Webinterface', '{1004}', false, 0, '${1004} - sommerterrasse mix'),
    (2014, 1791928800, NULL, 'Tide Machine - Jungle Garage Session', false, true, '', 'Webinterface', '{1005}', false, 0, '${1005} - jungle garage session'),
    (2015, 1792015200, NULL, 'Nova Kestrel und Marlo Venn - Wohnzimmer Recording', false, true, '', 'Webinterface', '{1001,1002}', false, 0, '${1001} und ${1002} - wohnzimmer recording'),
    (2016, 1792101600, NULL, 'Oskar Brandt - Sonnenaufgang am Deich', false, true, '', 'Webinterface', '{1007}', false, 0, '${1007} - sonnenaufgang am deich'),
    (2017, 1792188000, NULL, 'Warm-up Mix vom Sommerfest', false, false, '', 'Webinterface', '{}', false, 0, 'warm up mix vom sommerfest'),
    (2018, 1792274400, NULL, 'Quarzwerk - Clubnacht Mitschnitt', false, true, '', 'Webinterface', '{1006}', false, 0, '${1006} - clubnacht mitschnitt'),
    (2019, 1792360800, NULL, 'Mira Solenne - Circuit Breaker 010', false, true, '', 'rss', '{1009}', false, 0, '${1009} - circuit breaker 010'),
    (2020, 1790287200, NULL, 'Tide Machine - Bassline Bulletin 057', false, true, '', 'rss', '{1005}', false, 0, '${1005} - bassline bulletin 057');

-- Tracks. Metadaten (Dauer, Größe, md5) sind realistische Platzhalter; die Dateien von
-- scripts/make-test-audio.sh sind nur wenige Sekunden lang. Ein Track-Scan (forcemp3info) überschreibt die Zeilen.
INSERT INTO mischungxl_nodes_tracks (nid, pos, filestorage, filepathrelative, downloadfilename, filesize, mp3duration, mp3frequency, mp3bitrate, mp3mode, artists, title, filemd5) VALUES
    (2001, 1, 1, '/2001/listen.mp3', 'nova kestrel - deep session 041 2026-10-01.mp3', 86688000, 3612, 44100, 192, 'joint stereo', 'nova kestrel', 'deep session 041', '66fdb081503a7823ea713ea0b892587b'),
    (2002, 1, 1, '/2002/marlo-venn-kellerfunk-112.mp3', 'marlo venn - kellerfunk podcast 112 2026-10-02.mp3', 84960000, 3540, 44100, 192, 'joint stereo', 'marlo venn', 'kellerfunk podcast 112', 'f057e97ee07e6e25b7ceeb25cd35e5fb'),
    (2003, 1, 1, '/2003/listen.mp3', 'halden frost - northern lights radio 203 2026-10-03.mp3', 172920000, 7205, 44100, 192, 'joint stereo', 'halden frost', 'northern lights radio 203', '53f6b522789e1ecee4f5cafdc32c6835'),
    (2004, 1, 1, '/2004/hafenfest-live.mp3', 'ilka sommer b2b nova kestrel - hafenfest live 2026-10-04.mp3', 129600000, 5400, 44100, 192, 'joint stereo', 'nova kestrel, ilka sommer', 'hafenfest live', 'c46f6d82a59989790dc9b44f540dce31'),
    (2005, 1, 1, '/2005/01 - Fabrikhalle Mix Teil 1.mp3', 'quarzwerk - fabrikhalle mix teil 1 und 2 2026-10-05 Part1.mp3', 72240000, 3010, 44100, 192, 'joint stereo', 'quarzwerk', 'fabrikhalle mix teil 1 und 2', '9dd9e120725ad1e763994357ceea5230'),
    (2005, 2, 1, '/2005/02 - Fabrikhalle Mix Teil 2.mp3', 'quarzwerk - fabrikhalle mix teil 1 und 2 2026-10-05 Part2.mp3', 70800000, 2950, 44100, 192, 'joint stereo', 'quarzwerk', 'fabrikhalle mix teil 1 und 2', '7eee14940431b84032b7dc3e2f4e13ab'),
    (2006, 1, 1, '/2006/listen.mp3', 'oskar brandt - horizonte 077 2026-10-06.mp3', 86424000, 3601, 44100, 192, 'joint stereo', 'oskar brandt', 'horizonte 077', 'cdb8460184e406c25a3426e470f51176'),
    (2007, 1, 1, '/2007/slow-motion-sunday-015.mp3', 'velvet orbit - slow motion sunday 015 2026-10-07.mp3', 101040000, 4210, 44100, 192, 'joint stereo', 'velvet orbit', 'slow motion sunday 015', '059406201f61f84da82abbe939b6fc5b'),
    (2008, 1, 1, '/2008/listen.mp3', 'mira solenne - circuit breaker 009 (radio edit) 2026-10-08.mp3', 79200000, 3300, 44100, 192, 'joint stereo', 'mira solenne', 'circuit breaker 009 (radio edit)', '56af1f8124f04d5bb6137d6ebc619400'),
    (2009, 1, 1, '/2009/bassline-bulletin-058.mp3', 'tide machine - bassline bulletin 058 2026-10-09.mp3', 87840000, 3660, 44100, 192, 'joint stereo', 'tide machine', 'bassline bulletin 058', '55259b7938362bf34539b15134904a92'),
    (2010, 1, 1, '/2010/01 - Low Tide.mp3', '01 - low tide.mp3', 7488000, 312, 44100, 192, 'joint stereo', 'velvet orbit', 'Low Tide', '063f0f55d258d15ebf6e21ada6058f33'),
    (2010, 2, 1, '/2010/02 - Driftwood.mp3', '02 - driftwood.mp3', 9720000, 405, 44100, 192, 'joint stereo', 'velvet orbit', 'Driftwood', '35cb30800bc9d8ffa34741d74d8c0a5f'),
    (2010, 3, 1, '/2010/03 - Salt Air.mp3', '03 - salt air.mp3', 8424000, 351, 44100, 192, 'joint stereo', 'velvet orbit', 'Salt Air', '5fce0b628e08b090ef5380c2c659535b'),
    (2010, 4, 1, '/2010/04 - Harbour Lights.mp3', '04 - harbour lights.mp3', 9312000, 388, 44100, 192, 'joint stereo', 'velvet orbit', 'Harbour Lights', '8d75556c1a20da049dfdd366b02b8616'),
    (2010, 5, 1, '/2010/05 - Fog Bank.mp3', '05 - fog bank.mp3', 7128000, 297, 44100, 192, 'joint stereo', 'velvet orbit', 'Fog Bank', '4ff0243cf7f78b98999f7848b7113874'),
    (2010, 6, 1, '/2010/06 - Northern Pier.mp3', '06 - northern pier.mp3', 10080000, 420, 44100, 192, 'joint stereo', 'velvet orbit', 'Northern Pier', 'dd6c58248ac7d6618f3b87c6d791714c'),
    (2010, 7, 1, '/2010/07 - Last Ferry.mp3', '07 - last ferry.mp3', 8784000, 366, 44100, 192, 'joint stereo', 'velvet orbit', 'Last Ferry', '5fc18fe603d7c002215561fdc0b887cd'),
    (2011, 1, 1, '/2011/listen.mp3', 'halden frost - northern lights radio 204 2026-10-11.mp3', 172560000, 7190, 44100, 192, 'joint stereo', 'halden frost', 'northern lights radio 204', '7c98975c77da1ce8f66466f47dfb2b6a'),
    (2012, 1, 1, '/2012/listen.mp3', 'marlo venn - kellerfunk podcast 113 2026-10-12.mp3', 85920000, 3580, 44100, 192, 'joint stereo', 'marlo venn', 'kellerfunk podcast 113', '919059a1d596afcaadaccbe98f5596dd'),
    (2013, 1, 1, '/2013/Ilka Sommer - Sommerterrasse Mix.mp3', 'ilka sommer - sommerterrasse mix 2026-10-13.mp3', 148800000, 3720, 44100, 320, 'joint stereo', 'ilka sommer', 'sommerterrasse mix', '57654931ac373a9e49d1f7232d6d66dd'),
    (2014, 1, 1, '/2014/jungle garage session.mp3', 'tide machine - jungle garage session 2026-10-14.mp3', 112000000, 2800, 44100, 320, 'joint stereo', 'tide machine', 'jungle garage session', '182aa43e68eecc9523d9fd0981d5a171'),
    (2015, 1, 1, '/2015/Wohnzimmer Recording.mp3', 'nova kestrel und marlo venn - wohnzimmer recording 2026-10-15.mp3', 199200000, 4980, 44100, 320, 'joint stereo', 'nova kestrel, marlo venn', 'wohnzimmer recording', '4202b4527923ad8dc25f902b4c73a136'),
    (2016, 1, 1, '/2016/sonnenaufgang-am-deich.mp3', 'oskar brandt - sonnenaufgang am deich 2026-10-16.mp3', 156200000, 3905, 44100, 320, 'joint stereo', 'oskar brandt', 'sonnenaufgang am deich', 'bd2ca6372c1790cbf98d40fde7e9eebf'),
    (2017, 1, 1, '/2017/warmup-sommerfest.mp3', 'warm up mix vom sommerfest 2026-10-17.mp3', 108000000, 2700, 44100, 320, 'joint stereo', NULL, 'warm up mix vom sommerfest', '36f3689d3792254bf36122169ce25c81'),
    (2018, 1, 1, '/2018/clubnacht-mitschnitt.mp3', 'quarzwerk - clubnacht mitschnitt 2026-10-18.mp3', 244800000, 6120, 44100, 320, 'joint stereo', 'quarzwerk', 'clubnacht mitschnitt', '3114dbb87d73a34bab6fa7ac2b511282'),
    (2020, 1, 1, '/2020/listen.mp3', 'tide machine - bassline bulletin 057 2026-09-25.mp3', 87600000, 3650, 44100, 192, 'joint stereo', 'tide machine', 'bassline bulletin 057', '965da3467808859b52e89e7678b5ade2');

-- Genres der Sets: bei taxonomy_by_dj die Genres aller zugeordneten Artists (wie setzeGenresVomDjFallsGewollt)
INSERT INTO term_node (nid, vid, tid)
SELECT DISTINCT n.nid, n.vid, tn.tid
FROM mischungxl_nodes mn
JOIN node n ON n.nid = mn.nid
JOIN node an ON an.nid = ANY (mn.artistnids)
JOIN term_node tn ON tn.nid = an.nid AND tn.vid = an.vid
WHERE mn.taxonomy_by_dj;

-- Manuell gesetzte Genres (Sets ohne taxonomy_by_dj) und Typ-Tags aus Vokabular 11 (167 set, 144 album)
INSERT INTO term_node (nid, vid, tid) VALUES
    (2001, 2001, 167),
    (2002, 2002, 167),
    (2003, 2003, 167),
    (2004, 2004, 167),
    (2005, 2005, 167),
    (2006, 2006, 167),
    (2007, 2007, 167),
    (2008, 2008, 167),
    (2009, 2009, 167),
    (2010, 2010, 144),
    (2011, 2011, 167),
    (2012, 2012, 167),
    (2013, 2013, 167),
    (2014, 2014, 167),
    (2015, 2015, 167),
    (2016, 2016, 167),
    (2017, 2017, 20),
    (2017, 2017, 167),
    (2018, 2018, 167),
    (2020, 2020, 167);

-- ---------------------------------------------------------------------------
-- B4. Drupal-Pflichtzeilen für alle Nodes (Sets und Artists)
-- ---------------------------------------------------------------------------
-- node_revisions: Titel muss mit node.title übereinstimmen (Drupal zeigt node_revisions.title an)
INSERT INTO node_revisions (nid, vid, uid, title, body, teaser, log, timestamp, format)
SELECT nid, vid, uid, title, '', '', '', changed, 0 FROM node;

-- node_comment_statistics wie comment_nodeapi('insert'); der Kommentar zu Set 2001 folgt unten
INSERT INTO node_comment_statistics (nid, last_comment_timestamp, last_comment_name, last_comment_uid, comment_count)
SELECT nid, created, NULL, uid, 0 FROM node;

-- ---------------------------------------------------------------------------
-- B5. Votes, Bookmarks, Play-Meldungen, Kommentar, Filter
-- ---------------------------------------------------------------------------
-- Votes: 1 = Bad, 3 = Neutral, 5 = Good
INSERT INTO nodevote (uid, nid, vote, timestamp) VALUES
    (2, 2001, 5, 1790967900),
    (2, 2002, 1, 1791008100),
    (2, 2003, 3, 1791146400),
    (2, 2006, 5, 1791388800),
    (2, 2013, 5, 1791963000),
    (4, 2001, 5, 1790974800),
    (4, 2007, 1, 1791453600),
    (3, 2009, 3, 1791647100);

INSERT INTO mischungxl_bookmarks (id, uid, nid, timestamp) VALUES
    (1, 2, 2003, 1791146460),
    (2, 2, 2009, 1791610200),
    (3, 2, 2015, 1792130400),
    (4, 4, 2006, 1791396000);

-- Play-Meldungen: zählende Tabelle und vollständiges Protokoll (hier identisch)
INSERT INTO mischungxl_listening (id, uid, nid, useragent, timestamp) VALUES
    (1, 2, 2001, 'ElectroBox@Web vdev', 1790964000),
    (2, 2, 2001, 'callerApp', 1791524700),
    (3, 2, 2003, 'callerApp', 1791140400),
    (4, 2, 2013, 'ElectroBox@Web vdev', 1791959400),
    (5, 4, 2006, 'XBMC/21.0/21.0', 1791392400),
    (6, 3, 2014, 'callerApp', 1792080000);
INSERT INTO mischungxl_listening_log (id, uid, nid, useragent, timestamp) VALUES
    (1, 2, 2001, 'ElectroBox@Web vdev', 1790964000),
    (2, 2, 2001, 'callerApp', 1791524700),
    (3, 2, 2003, 'callerApp', 1791140400),
    (4, 2, 2013, 'ElectroBox@Web vdev', 1791959400),
    (5, 4, 2006, 'XBMC/21.0/21.0', 1791392400),
    (6, 3, 2014, 'callerApp', 1792080000);

-- Kommentar (status 0 = veröffentlicht in Drupal 6) und passende Statistik
INSERT INTO comments (cid, pid, nid, uid, subject, comment, hostname, timestamp, status, format, thread, name, mail, homepage) VALUES
    (1, 0, 2001, 2, 'Starker Übergang', 'Der Übergang nach etwa 40 Minuten ist großartig.', '127.0.0.1', 1792519200, 0, 3, '01/', 'nutzer', '', '');
UPDATE node_comment_statistics SET last_comment_timestamp = 1792519200, last_comment_name = NULL, last_comment_uid = 2, comment_count = 1 WHERE nid = 2001;

-- Filter: Preset-Filter (is_preset, Eigentümer madmin) und ein eigener Filter des Nutzers
-- mode = Basisfilter (constants.php): 0 alle, 4 Meine Best-Of, 5 Fremde Best-Of
INSERT INTO mischungxl_filter (filterid, uid, filtername, is_preset, titlesearch, exclude_titlesearch, include_tags, exclude_tags, include_tags_exclude, artistnids, uploaders, mode, bookmarked, lastheard, notheard, notvoted, score, myvotes, entriesperartist, ignore_entries_from_artists_voted_last_x_days, ignore_entries_from_artists_listened_last_x_days) VALUES
    (1, 4, 'Alle Sets', true, '', '', NULL, NULL, false, NULL, NULL, 0, false, false, false, false, false, NULL, 0, 0, 0),
    (2, 4, 'Meine Best-Of', true, '', '', NULL, NULL, false, NULL, NULL, 4, false, false, false, false, false, NULL, 0, 0, 0),
    (3, 4, 'Fremde Best-Of', true, '', '', NULL, NULL, false, NULL, NULL, 5, false, false, false, false, false, NULL, 0, 0, 0),
    (4, 4, 'Empfehlungen', true, '', '', NULL, NULL, false, NULL, NULL, 0, false, false, false, true, true, NULL, 1, 0, 0),
    (5, 2, 'Techno ungehört', false, '', '/ live /', '{118}', NULL, false, NULL, NULL, 0, false, false, true, false, false, NULL, 0, 0, 0);

-- Scores (5 Teilwerte wie der Score-Job; Summe je Nutzer und Set verschieden)
INSERT INTO mischungxl_scores (nid, uid, timestamp, score)
SELECT n.nid, u.uid, 1792500000,
       ARRAY[(n.nid * u.f1) % 1000, (n.nid * u.f2) % 1000, (n.nid * 11) % 1000, (n.nid * 7) % 1000, n.nid % 97]::smallint[]
  FROM node n
  JOIN mischungxl_nodes mn ON mn.nid = n.nid
 CROSS JOIN (VALUES (2, 37, 53), (4, 61, 29)) AS u(uid, f1, f2)
 WHERE n.status = 1;

-- =============================================================================
-- Teil C: Sequenzen hinter die höchsten IDs setzen
-- =============================================================================
SELECT setval('users_uid_seq', (SELECT max(uid) FROM users));
SELECT setval('node_nid_seq', (SELECT max(nid) FROM node));
SELECT setval('node_revisions_vid_seq', (SELECT max(vid) FROM node_revisions));
SELECT setval('mischungxl_artist_nodes_djid_seq', (SELECT max(djid) FROM mischungxl_artist_nodes));
SELECT setval('comments_cid_seq', (SELECT max(cid) FROM comments));
SELECT setval('mischungxl_bookmarks_id_seq', (SELECT max(id) FROM mischungxl_bookmarks));
SELECT setval('mischungxl_listening_2_id_seq', (SELECT max(id) FROM mischungxl_listening));
SELECT setval('mischungxl_listening_id_seq', (SELECT max(id) FROM mischungxl_listening_log));
SELECT setval('mischungxl_filter_filterid_seq', (SELECT max(filterid) FROM mischungxl_filter));
SELECT setval('role_rid_seq', (SELECT max(rid) FROM role));
SELECT setval('permission_pid_seq', (SELECT max(pid) FROM permission));
SELECT setval('filter_formats_format_seq', (SELECT max(format) FROM filter_formats));
SELECT setval('filters_fid_seq', (SELECT max(fid) FROM filters));
SELECT setval('vocabulary_vid_seq', (SELECT max(vid) FROM vocabulary));
SELECT setval('term_data_tid_seq', (SELECT max(tid) FROM term_data));
SELECT setval('term_synonym_tsid_seq', (SELECT max(tsid) FROM term_synonym));
SELECT setval('blocks_bid_seq', (SELECT max(bid) FROM blocks));
SELECT setval('services_endpoint_eid_seq', (SELECT max(eid) FROM services_endpoint));

COMMIT;
