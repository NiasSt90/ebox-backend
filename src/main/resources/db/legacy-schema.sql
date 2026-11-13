--
-- PostgreSQL database dump
--

-- Dumped from database version 17.5 (Debian 17.5-1.pgdg120+1)
-- Dumped by pg_dump version 17.5 (Debian 17.5-1.pgdg120+1)

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET transaction_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

--
-- Name: bigint_unsigned; Type: DOMAIN; Schema: public; Owner: mt
--

CREATE DOMAIN public.bigint_unsigned AS bigint
	CONSTRAINT bigint_unsigned_check CHECK ((VALUE >= 0));


ALTER DOMAIN public.bigint_unsigned OWNER TO mt;

--
-- Name: int_unsigned; Type: DOMAIN; Schema: public; Owner: mt
--

CREATE DOMAIN public.int_unsigned AS integer
	CONSTRAINT int_unsigned_check CHECK ((VALUE >= 0));


ALTER DOMAIN public.int_unsigned OWNER TO mt;

--
-- Name: smallint_unsigned; Type: DOMAIN; Schema: public; Owner: mt
--

CREATE DOMAIN public.smallint_unsigned AS smallint
	CONSTRAINT smallint_unsigned_check CHECK ((VALUE >= 0));


ALTER DOMAIN public.smallint_unsigned OWNER TO mt;

--
-- Name: _update_mischungxl_nodes(); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public._update_mischungxl_nodes() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
  DECLARE x TEXT;
  BEGIN
    PERFORM setdjid(mn.nid)
    FROM mischungxl_nodes mn
      JOIN node n
        ON n.nid = mn.nid
    WHERE n.title ILIKE '%' || NEW.djname || '%';
    UPDATE node SET changed=extract(epoch from now())::INTEGER WHERE nid in (
      SELECT mn.nid
      FROM mischungxl_nodes mn
        JOIN node n
          ON n.nid = mn.nid
      WHERE n.title ILIKE '%' || NEW.djname || '%' AND n.status=1
    );
    RETURN NEW;
  END
  $$;


ALTER FUNCTION public._update_mischungxl_nodes() OWNER TO mt;

--
-- Name: concat(text, text); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.concat(text, text) RETURNS text
    LANGUAGE sql
    AS $_$SELECT $1 || $2;$_$;


ALTER FUNCTION public.concat(text, text) OWNER TO mt;

--
-- Name: greatest(numeric, numeric); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public."greatest"(numeric, numeric) RETURNS numeric
    LANGUAGE sql
    AS $_$SELECT CASE WHEN (($1 > $2) OR ($2 IS NULL)) THEN $1 ELSE $2 END;$_$;


ALTER FUNCTION public."greatest"(numeric, numeric) OWNER TO mt;

--
-- Name: greatest(numeric, numeric, numeric); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public."greatest"(numeric, numeric, numeric) RETURNS numeric
    LANGUAGE sql
    AS $_$SELECT greatest($1, greatest($2, $3));$_$;


ALTER FUNCTION public."greatest"(numeric, numeric, numeric) OWNER TO mt;

--
-- Name: if(boolean, integer, integer); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.if(boolean, integer, integer) RETURNS integer
    LANGUAGE sql
    AS $_$SELECT CASE WHEN $1 THEN $2 ELSE $3 END;$_$;


ALTER FUNCTION public.if(boolean, integer, integer) OWNER TO mt;

--
-- Name: if(boolean, text, text); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.if(boolean, text, text) RETURNS text
    LANGUAGE sql
    AS $_$SELECT CASE WHEN $1 THEN $2 ELSE $3 END;$_$;


ALTER FUNCTION public.if(boolean, text, text) OWNER TO mt;

--
-- Name: mxl_del_term_tree_on_node(integer, integer); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.mxl_del_term_tree_on_node(parent_tid integer, nid integer) RETURNS void
    LANGUAGE sql
    AS $_$
  DELETE FROM term_node
  WHERE
    vid in (
      SELECT
        v.vid
      FROM node n
        JOIN node_revisions v ON n.vid=v.vid
      WHERE n.nid=$2
    )
    AND (ARRAY[tid::INTEGER] && mxl_get_child_terms($1)
      OR tid=$1)
  $_$;


ALTER FUNCTION public.mxl_del_term_tree_on_node(parent_tid integer, nid integer) OWNER TO mt;

--
-- Name: mxl_erzeuge_regexp(text); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.mxl_erzeuge_regexp(text) RETURNS text
    LANGUAGE sql STABLE
    AS $_$
SELECT
  '(.*)\m'
  || regexp_quote($1)
  || '\M(.*)';
$_$;


ALTER FUNCTION public.mxl_erzeuge_regexp(text) OWNER TO mt;

--
-- Name: mxl_erzeuge_regexp2(text); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.mxl_erzeuge_regexp2(text) RETURNS text
    LANGUAGE sql STABLE
    AS $_$
SELECT
  '(.*)\\m'
  || regexp_quote($1)
  || '\\M(.*)';
$_$;


ALTER FUNCTION public.mxl_erzeuge_regexp2(text) OWNER TO mt;

--
-- Name: mxl_finde_artist_nids_fuer_node(integer); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.mxl_finde_artist_nids_fuer_node(integer) RETURNS TABLE(nids integer[], title character varying)
    LANGUAGE sql
    AS $_$
select * FROM
      mxl_finde_artist_nids_fuer_title((SELECT n.title from
      mischungxl_nodes mn JOIN node n ON n.nid=mn.nid WHERE mn.nid=$1)::TEXT);
$_$;


ALTER FUNCTION public.mxl_finde_artist_nids_fuer_node(integer) OWNER TO mt;

--
-- Name: mxl_finde_artist_nids_fuer_title(text); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.mxl_finde_artist_nids_fuer_title(text, OUT nids integer[], OUT title text) RETURNS record
    LANGUAGE plpgsql
    AS $_$
DECLARE
    row                 RECORD;
    cleanTitle          TEXT;
BEGIN
    cleanTitle := $1;
    IF (cleanTitle ~* '^va\M.*$')
    THEN
        title := cleanTitle;
        nids := ARRAY [(SELECT n.nid
                        FROM mischungxl_artist_nodes an
                                 JOIN node n ON n.nid = an.nid
                        WHERE n.title = 'va' AND n.status = 1
                        LIMIT 1)];
        title := regexp_replace(cleanTitle, '^va\M(.*)$', '${' || nids [1] || '}' || E'\\1', 'gi');
    ELSE
        FOR row IN
            SELECT
                nid,
                name,
                testname,
                regex,
                regex_with_wboundaries
            FROM (
                     SELECT
                         nid,
                         name,
                         testname,
                         regexp_quote(testname)       AS regex,
                         mxl_erzeuge_regexp(testname) AS regex_with_wboundaries
                     FROM (
                              SELECT
                                  nid,
                                  name,
                                  unnest(aliases || ARRAY [name]) AS testname
                                  --mxl_erzeuge_regexp(unnest(aliases || ARRAY [name])) AS term
                              FROM mischungxl_artist_nodes
                              WHERE artisttype != 'blacklisted') testnames
                     WHERE $1 ILIKE '%' || testnames.testname || '%') relevant_testnames
            WHERE $1 ~* relevant_testnames.regex_with_wboundaries
            ORDER BY length(relevant_testnames.regex) DESC
            LOOP

                IF (
                            cleanTitle ~* ('^' || row.regex || '\M')
                        OR cleanTitle ~* ('- \m' || row.regex || '$')
                        OR cleanTitle ~* ('\mwith (.* and )?' || row.regex || '( and .*)?\M')
                        OR cleanTitle ~* ('\( ' || row.regex || '\)')
                        OR cleanTitle ~* ('\m' || row.regex || ' official\M')
                        OR cleanTitle ~* ('\mb2b ' || row.regex || '\M')
                        OR cleanTitle ~* ('\mdj ' || row.regex || '\M')
                        OR cleanTitle ~* ('\m(.* and )?' || row.regex || '( and .*)? guest ?mix\M')
                        OR cleanTitle ~* ('\mguest ?mix (.* and )?' || row.regex || '( and .*)?\M')
                        OR cleanTitle ~* ('\mguests?( dj)? (.* and )?' || row.regex || '( and .*)?\M')
                        OR (SELECT sum(array_length(regexp_split_to_array(row.testname, '\s'), 1))) >= 2
                    )
                THEN
                    WHILE (cleanTitle !=
                           regexp_replace(cleanTitle, row.regex_with_wboundaries, E'\\1' || '${' || row.nid || '}' || E'\\2',
                                          'gi'))
                        LOOP
                            cleanTitle = regexp_replace(cleanTitle, row.regex_with_wboundaries,
                                                        E'\\1' || '${' || row.nid || '}' || E'\\2', 'gi');
                        END LOOP;
                    nids := nids || row.nid;
                END IF;
            END LOOP;
        title := cleanTitle;
    END IF;
END
$_$;


ALTER FUNCTION public.mxl_finde_artist_nids_fuer_title(text, OUT nids integer[], OUT title text) OWNER TO mt;

--
-- Name: mxl_finde_duplikate_fuer_nid(integer); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.mxl_finde_duplikate_fuer_nid(node_id integer) RETURNS SETOF integer
    LANGUAGE sql
    AS $_$
SELECT n.nid FROM node n
  JOIN mischungxl_nodes mn ON mn.nid=n.nid
  LEFT JOIN mischungxl_artist_nodes an ON ARRAY[an.nid] && mn.artistnids
WHERE
  n.nid != $1
  AND
  ((array_length(mn.artistnids,1) is null AND lower(n.title)=(SELECT lower(n.title) FROM node n WHERE n.nid=$1))
   OR
   (
     mn.setcreated>3600 AND
     NOT (SELECT artistnids FROM mischungxl_nodes WHERE nid=$1) && (SELECT array_agg(ann.nid) from node ann JOIN mischungxl_artist_nodes an ON an.nid=ann.nid WHERE lower(ann.title)='va')
     AND
     (SELECT artistnids FROM mischungxl_nodes WHERE nid=$1) && mn.artistnids
     AND date_trunc('DAY',to_timestamp(mn.setcreated)) = (SELECT date_trunc('DAY', to_timestamp(setcreated)) FROM
       mischungxl_nodes
     WHERE nid=$1)
   ))
$_$;


ALTER FUNCTION public.mxl_finde_duplikate_fuer_nid(node_id integer) OWNER TO mt;

--
-- Name: mxl_get_child_terms(integer); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.mxl_get_child_terms(parent_tid integer) RETURNS integer[]
    LANGUAGE sql
    AS $_$
  SELECT array_agg(tid) FROM
    (SELECT tid FROM term_hierarchy WHERE parent=$1
    UNION SELECT unnest(mxl_get_leave_terms(tid)) as tid FROM term_hierarchy WHERE parent=$1) childs
$_$;


ALTER FUNCTION public.mxl_get_child_terms(parent_tid integer) OWNER TO mt;

--
-- Name: mxl_get_leave_terms(integer); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.mxl_get_leave_terms(parentid integer) RETURNS integer[]
    LANGUAGE sql
    AS $_$
  SELECT array_agg(tid) FROM
    (SELECT tid FROM term_hierarchy WHERE parent=$1
    UNION SELECT unnest(mxl_get_leave_terms(tid)) as tid FROM term_hierarchy WHERE parent=$1) childs
    WHERE tid not in (SELECT DISTINCT parent from term_hierarchy)
$_$;


ALTER FUNCTION public.mxl_get_leave_terms(parentid integer) OWNER TO mt;

--
-- Name: mxl_get_score_data(integer, integer); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.mxl_get_score_data(nid integer, uid integer, OUT scores integer[], OUT userscores integer[], OUT userscore integer) RETURNS record
    LANGUAGE plpgsql STABLE
    AS $_$
DECLARE
  row                     RECORD;
  scores_original         INT[];
  user_scoring_vector     INT[];
  user_scoring_vector_sum INT;
  userscores_sum          INT;
BEGIN
  scores := null;
  userscore := null;
  userscores := null;

  scores_original := (SELECT score FROM mischungxl_scores s WHERE s.uid=$2 AND s.nid=$1 LIMIT 1);
  IF (scores_original is null) THEN
    RETURN;
  END IF;

  user_scoring_vector := (SELECT string_to_array(trim('[]' FROM us.value),',') FROM mischungxl_user_settings us WHERE us.uid=$2 AND us.name='scoring_vector');

  IF (user_scoring_vector is NULL OR array_length(user_scoring_vector,1) != array_length(scores_original,1)) THEN
    user_scoring_vector := ARRAY[]::INT[];
    FOR i in 1 .. array_upper(scores_original,1) LOOP
      user_scoring_vector[i] := 1;
    END LOOP;
  END IF;

  scores := ARRAY[]::INT[];
  FOR i in 1 .. array_upper(scores_original,1) LOOP
    scores[i] := round(scores_original[i]);
  END LOOP;

  user_scoring_vector_sum := (SELECT sum(a.oneint) FROM (SELECT unnest(user_scoring_vector) as oneint) a);

  userscores := ARRAY[]::INT[];
  userscores_sum := 0;
  FOR i in 1 .. array_upper(scores,1) LOOP
    userscores[i] := round(scores[i] * user_scoring_vector[i]::FLOAT / user_scoring_vector_sum * array_length(scores,1));
    userscores_sum := userscores_sum + userscores[i];
  END LOOP;
  userscore := round(userscores_sum::FLOAT);
END
$_$;


ALTER FUNCTION public.mxl_get_score_data(nid integer, uid integer, OUT scores integer[], OUT userscores integer[], OUT userscore integer) OWNER TO mt;

--
-- Name: mxl_get_term_by_name(character varying); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.mxl_get_term_by_name(tname character varying) RETURNS integer
    LANGUAGE sql
    AS $_$
  SELECT tid FROM term_data
  WHERE
    vid in (SELECT vid FROM vocabulary WHERE name='mischungxl')
    AND name=$1;
$_$;


ALTER FUNCTION public.mxl_get_term_by_name(tname character varying) OWNER TO mt;

--
-- Name: mxl_get_tree_terms(integer); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.mxl_get_tree_terms(parent_tid integer) RETURNS integer[]
    LANGUAGE sql
    AS $_$
  SELECT array_agg(tid) FROM
    (SELECT tid FROM term_hierarchy WHERE parent=$1
     UNION SELECT unnest(mxl_get_leave_terms(tid)) as tid FROM term_hierarchy WHERE parent=$1
     UNION SELECT $1 as tid) childs
  $_$;


ALTER FUNCTION public.mxl_get_tree_terms(parent_tid integer) OWNER TO mt;

--
-- Name: mxl_insert_artist(character varying, character varying[], character varying, text, character varying, integer, integer, integer[]); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.mxl_insert_artist(character varying, character varying[], character varying, text, character varying, integer, integer, integer[]) RETURNS integer
    LANGUAGE plpgsql
    AS $_$
DECLARE
  intvid BIGINT;
  intnid BIGINT;
  timenow BIGINT;
BEGIN
  intnid = nextval('node_nid_seq');
  intvid = nextval('node_revisions_vid_seq');
  timenow = EXTRACT (EPOCH FROM now())::INTEGER;

  INSERT INTO
    node_revisions (nid,vid,uid,title,body,teaser,log,timestamp,format)
  VALUES (intnid,intvid,0,$1,'','','',timenow,0);

  INSERT INTO
    node (nid,vid,type,language,title,uid,status,created,changed,comment,promote,moderate,sticky,tnid,translate)
  VALUES (intnid,intvid, 'mischungxlartist', 'de', $1, 0, 1, timenow, timenow, 0, 0, 0, 0, 0, 0);

  INSERT INTO
    mischungxl_artist_nodes
    (nid,
     name,
     aliases,
     country,
     lastfm_artistinfo,
     lastfm_artistname,
     lastfm_artistinfo_timestamp,
     djid
    )
  VALUES (
    intnid,$1,$2,$3,$4,$5,$6,$7);

  --IF array_length($8,1)>0 THEN
    INSERT INTO term_node (tid ,vid, nid)
      SELECT * FROM (
      SELECT unnest($8) as tid,intvid,intnid) la WHERE la.tid IS NOT NULL;
  --END IF;
  UPDATE mischungxl_nodes SET artistnids=ARRAY[intnid] WHERE dj=$7;
  RETURN intnid;
END
$_$;


ALTER FUNCTION public.mxl_insert_artist(character varying, character varying[], character varying, text, character varying, integer, integer, integer[]) OWNER TO mt;

--
-- Name: mxl_insert_vocabular(character varying); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.mxl_insert_vocabular(character varying) RETURNS integer
    LANGUAGE plpgsql
    AS $_$
DECLARE
  intvid BIGINT;
  timenow BIGINT;
BEGIN
  intvid = nextval('vocabulary_vid_seq');
  timenow = EXTRACT (EPOCH FROM now())::INTEGER;

  INSERT INTO vocabulary
  (name, description, help, relations, hierarchy, multiple, required, tags, module, weight, vid)
  VALUES ($1, '', '', 1, 0, 1, 0, 0, 'taxonomy', 0, intvid);
  INSERT INTO vocabulary_node_types (vid, type) VALUES (intvid, 'mischungxl');
  RETURN intvid;
END
$_$;


ALTER FUNCTION public.mxl_insert_vocabular(character varying) OWNER TO mt;

--
-- Name: mxl_set_genres_on_artist(text[], integer); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.mxl_set_genres_on_artist(text[], integer) RETURNS void
    LANGUAGE sql
    AS $_$
  -- lösche alle terms vom artist
  DELETE FROM term_node WHERE vid in
    (SELECT
       tn.vid
     FROM term_node tn
       JOIN term_data td ON tn.tid = td.tid
       JOIN vocabulary v ON v.vid = td.vid
       JOIN node n ON tn.vid = n.vid
       JOIN mischungxl_artist_nodes an ON an.nid = tn.nid
     WHERE n.nid=$2);

  -- alle terms selektieren die auf die strings passen und zum artist hinzufügen
  INSERT INTO term_node(nid, vid, tid)
    SELECT
      $2 as nid,
      (SELECT n.vid FROM mischungxl_artist_nodes an JOIN node n ON n.nid=an.nid WHERE an.nid=$2) as vid,
      tids.tid
    FROM (
           SELECT
             DISTINCT unnest(mxl_get_tree_terms(td.tid)) as tid
           FROM
             term_data td
             JOIN vocabulary v ON v.vid = td.vid
             JOIN (SELECT unnest($1) as name) tags ON position(tags.name in td.name)>0
           WHERE v.name = 'Genres') tids
  ;
  $_$;


ALTER FUNCTION public.mxl_set_genres_on_artist(text[], integer) OWNER TO mt;

--
-- Name: mxl_setterm(character varying, character varying, integer); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.mxl_setterm(termname character varying, vname character varying, nid integer) RETURNS void
    LANGUAGE sql
    AS $_$
INSERT INTO term_node (nid, vid, tid)
  SELECT
    $3                                            AS nid,
    (SELECT vid
     FROM node n
     WHERE n.nid = $3)                            AS vid,
    (SELECT tid
     FROM term_data
     WHERE vid = (SELECT vid
                  FROM vocabulary
                  WHERE name = $2) AND name = $1) AS tid
  WHERE NOT EXISTS(
      SELECT n.nid
      FROM node n
        JOIN term_node tn ON tn.vid = n.vid
        JOIN term_data td ON td.tid = tn.tid
        JOIN vocabulary v ON td.vid = v.vid
      WHERE n.nid = $3 AND td.name = $1 AND td.vid = (SELECT vid
                                                      FROM vocabulary
                                                      WHERE name = $2));
$_$;


ALTER FUNCTION public.mxl_setterm(termname character varying, vname character varying, nid integer) OWNER TO mt;

--
-- Name: mxl_setze_nodes_auf_redetect_artist(integer); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.mxl_setze_nodes_auf_redetect_artist(integer) RETURNS void
    LANGUAGE sql
    AS $_$
UPDATE mischungxl_nodes
SET need_update = TRUE
WHERE nid in
      (SELECT DISTINCT nid from (

                                    SELECT
                                        mn.nid,mn.artistnids
                                    FROM mischungxl_nodes mn
                                             JOIN node n ON mn.nid = n.nid AND n.status = 1
                                             JOIN
                                         (SELECT an.nid
                                               , an.name
                                               , unnest(an.aliases || ARRAY [an.name]) as testname
                                               , mxl_erzeuge_regexp(unnest(an.aliases || ARRAY [an.name])) AS term
                                          FROM mischungxl_artist_nodes an
                                                   JOIN node n ON n.nid = an.nid
                                          WHERE an.nid = $1
                                         ) regex ON n.title ~* regex.term
                                    UNION
                                    (SELECT n.nid, artistnids FROM mischungxl_nodes mn
                                                                       JOIN node n ON mn.nid = n.nid AND n.status = 1
                                     WHERE
                                             artistnids && ARRAY[$1])) un
       WHERE not (artistnids && (SELECT array(SELECT n.nid FROM mischungxl_artist_nodes an JOIN node n ON n.nid=an.nid WHERE lower(n.title)='va'))) OR artistnids is null
      );
$_$;


ALTER FUNCTION public.mxl_setze_nodes_auf_redetect_artist(integer) OWNER TO mt;

--
-- Name: mxl_unsetterm(character varying, character varying, integer); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.mxl_unsetterm(termname character varying, vname character varying, nid integer) RETURNS void
    LANGUAGE sql
    AS $_$
DELETE FROM term_node tnd
USING (
        SELECT
          tn.nid,
          tn.vid,
          tn.tid
        FROM term_node tn
          JOIN term_data td ON tn.tid = td.tid
          JOIN vocabulary v ON v.vid = td.vid
          JOIN node n ON tn.vid = n.vid
        WHERE n.nid = $3 AND v.name = $2 AND td.name = $1) AS tns
WHERE tnd.nid = tns.nid AND tnd.vid = tns.vid AND tnd.tid = tns.tid;
$_$;


ALTER FUNCTION public.mxl_unsetterm(termname character varying, vname character varying, nid integer) OWNER TO mt;

--
-- Name: rand(); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.rand() RETURNS double precision
    LANGUAGE sql
    AS $$SELECT random();$$;


ALTER FUNCTION public.rand() OWNER TO mt;

--
-- Name: regexp_quote(text); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.regexp_quote(text) RETURNS text
    LANGUAGE plpgsql STABLE
    AS $_$
/*******************************************************************************
 * Function Name: regexp_quote
 * In-coming Param:
 *   The string to decoded and convert into a set of text arrays.
 * Returns:
 *   This function produces a TEXT that can be used as a regular expression
 *   pattern that would match the input as if it were a literal pattern.
 * Description:
 *   Takes in a TEXT in and escapes all of the necessary characters so that
 *   the output can be used as a regular expression to match the input as if
 *   it were a literal pattern.
 * Created On: 2012-07-10
 * Updated On: 2012-07-10
 * Author: Chris West
 ******************************************************************************/
BEGIN
  RETURN REGEXP_REPLACE($1, '([[\](){}\.\\+\\*^$|\\\\?-])', '\\\\\1', 'g');
END;
$_$;


ALTER FUNCTION public.regexp_quote(text) OWNER TO mt;

--
-- Name: register_patch(character varying, character varying); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.register_patch(character varying, character varying) RETURNS integer
    LANGUAGE plpgsql
    AS $_$
	DECLARE
		pname ALIAS FOR $1;
		precond ALIAS FOR $2;
		i RECORD;
	BEGIN
		-- check precondition
		IF NOT precond IS NULL THEN
			FOR i IN EXECUTE 'SELECT * FROM sys_dbpatchlevel WHERE pname = ' || quote_literal(precond) LOOP
			END LOOP;
			IF i.pname IS NULL THEN
				RAISE EXCEPTION 'Required precondition failed! %', precond;
			END IF;
		END IF;
		-- check patch already exists
		FOR i IN EXECUTE 'SELECT * FROM sys_dbpatchlevel WHERE pname = ' || quote_literal(pname) LOOP
			RAISE EXCEPTION 'Patch already exists! %', pname;
		END LOOP;
		-- insert patch
		INSERT INTO sys_dbpatchlevel VALUES (pname, precond, NOW());
		RETURN 0;
	END
$_$;


ALTER FUNCTION public.register_patch(character varying, character varying) OWNER TO mt;

--
-- Name: strip_releasegroups(text); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.strip_releasegroups(title text) RETURNS text
    LANGUAGE plpgsql IMMUTABLE STRICT
    AS $_$
DECLARE clean TEXT;
BEGIN
    clean := $1;
    clean := lower(clean);
    clean := REGEXP_REPLACE(clean, E'\\mglobal-sets\.com\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mread.nfo\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mdelta fm 90\.3\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mwww\.audiomaniacs\.de\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\maudiomaniacs\.de\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mroutetwelv\.com\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\m\[www\.edmtunes\.com\]\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mwww\.ump3\.de\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mmixfm\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mdrechtstad fm\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mwww.mixing\.dj\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mmixing\.dj\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mmixing\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mlivesetsarchive\.com\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mvibe fm\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mpure fm\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mplanet radio\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\md[ ]+and[ ]+b\\M', 'drum and base', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mproton radio\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mfm brussel\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mwww\.edmtunes\.com\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mkillingbeatsdotcom\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mkillingbeats\.com\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mwww\.mixing\.hu\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mkillingbeats\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\m(at )?big city beats\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mfm eithel\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mfrisky radio\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mgti\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\msat\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mdab\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\msbd\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mline\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\m-M\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mcable\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mump3\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mptc\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mmod\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\m1king\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mume\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\m1real\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mWeLoveaTrance\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mtalion\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mVrx\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mxds\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mhq\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\moma\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\m1xtra\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mwmc\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mps\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mdvbc\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mdvbs\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\metlm\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mqrip\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mdfc\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mm1x\\M', 'mix', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mdvb\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mRip\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mv\.i\.p\.?', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mmd\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'\\mfm\\M', ' ', 'ig');
    clean := REGEXP_REPLACE(clean, E'–', '-', 'g');
    clean := REGEXP_REPLACE(clean, E'[ ]{2,}', ' ', 'g');
    clean := REGEXP_REPLACE(clean, E'\\( *\\)', ' ', 'g');
    clean := REGEXP_REPLACE(clean, E'\\[ *\\]', ' ', 'g');
    clean := REGEXP_REPLACE(clean, E'(^ \\- | \\- $)', '', 'g');
    clean := TRIM(clean);
    clean := REGEXP_REPLACE(clean, E'[ ]{2,}', ' ', 'g');
    RETURN clean;
END
$_$;


ALTER FUNCTION public.strip_releasegroups(title text) OWNER TO mt;

--
-- Name: strip_specialchars(text); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.strip_specialchars(title text) RETURNS text
    LANGUAGE plpgsql
    AS $_$
DECLARE clean text;
BEGIN
    clean := $1;
    clean := lower(clean);
    clean := (SELECT REGEXP_REPLACE(clean, E'(\\|\\||___|_-_| - | – )', ' =supertrenner= ','g'));
    clean := (SELECT REGEXP_REPLACE(clean, E'&#038;',' and ','g'));
    clean := (SELECT REGEXP_REPLACE(clean, E'&',' and ','g'));
    clean := (SELECT REGEXP_REPLACE(clean, E'[\\–\\.\\+_\\-]',' ','g'));
    clean := (SELECT REGEXP_REPLACE(clean, E'\\m''\\m',' ','ig'));
    clean := (SELECT REGEXP_REPLACE(clean, E'[ ]{2,}',' ','g'));
    clean := (SELECT REGEXP_REPLACE(clean, E'\\( *\\)',' ','g'));
    clean := (SELECT REGEXP_REPLACE(clean, E'\\[ *\\]',' ','g'));
    clean := (SELECT TRIM(clean));
    clean := (SELECT REGEXP_REPLACE(clean, E'(^=supertrenner=|=supertrenner=$)','','g'));
    clean := (SELECT REGEXP_REPLACE(clean, E'=supertrenner=',' - ','g'));
    clean := (SELECT REGEXP_REPLACE(clean, E'[ ]{2,}',' ','g'));
    clean := (SELECT TRIM(clean));
    RETURN clean;
END
$_$;


ALTER FUNCTION public.strip_specialchars(title text) OWNER TO mt;

--
-- Name: update_lastlistening(); Type: FUNCTION; Schema: public; Owner: mt
--

CREATE FUNCTION public.update_lastlistening() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
  BEGIN
    DELETE FROM public.mischungxl_lastlistening;
    INSERT INTO public.mischungxl_lastlistening
      SELECT
        l.nid,
        n.title,
        l.uid,
        l.useragent,
        n.tname,
        n.setcreated,
        n.created,
        l.timestamp,
        n.djname,
        n.djid
      FROM (
             SELECT
               nid,
               uid,
               timestamp,
               useragent,
               row_number()
               OVER (PARTITION BY uid
                 ORDER BY timestamp DESC) AS row
             FROM mischungxl_listening
             WHERE timestamp > (NOW() - '120 minutes' :: INTERVAL)) l
        JOIN view_mischungxl_nodes n
          ON (n.nid = l.nid)
      WHERE l.row = 1
      ORDER BY l.timestamp DESC;
    RETURN new;
  END
  $$;


ALTER FUNCTION public.update_lastlistening() OWNER TO mt;

SET default_tablespace = '';

SET default_table_access_method = heap;

--
-- Name: access; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.access (
    aid integer NOT NULL,
    mask character varying(255) DEFAULT ''::character varying NOT NULL,
    type character varying(255) DEFAULT ''::character varying NOT NULL,
    status smallint DEFAULT 0 NOT NULL
);


ALTER TABLE public.access OWNER TO mt;

--
-- Name: access_aid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.access_aid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.access_aid_seq OWNER TO mt;

--
-- Name: access_aid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.access_aid_seq OWNED BY public.access.aid;


--
-- Name: actions; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.actions (
    aid character varying(255) DEFAULT '0'::character varying NOT NULL,
    type character varying(32) DEFAULT ''::character varying NOT NULL,
    callback character varying(255) DEFAULT ''::character varying NOT NULL,
    parameters text NOT NULL,
    description character varying(255) DEFAULT '0'::character varying NOT NULL
);


ALTER TABLE public.actions OWNER TO mt;

--
-- Name: actions_aid; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.actions_aid (
    aid integer NOT NULL,
    CONSTRAINT actions_aid_aid_check CHECK ((aid >= 0))
);


ALTER TABLE public.actions_aid OWNER TO mt;

--
-- Name: actions_aid_aid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.actions_aid_aid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.actions_aid_aid_seq OWNER TO mt;

--
-- Name: actions_aid_aid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.actions_aid_aid_seq OWNED BY public.actions_aid.aid;


--
-- Name: aggregator_category; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.aggregator_category (
    cid integer NOT NULL,
    title character varying(255) DEFAULT ''::character varying NOT NULL,
    description text NOT NULL,
    block smallint DEFAULT 0 NOT NULL
);


ALTER TABLE public.aggregator_category OWNER TO mt;

--
-- Name: aggregator_category_cid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.aggregator_category_cid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.aggregator_category_cid_seq OWNER TO mt;

--
-- Name: aggregator_category_cid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.aggregator_category_cid_seq OWNED BY public.aggregator_category.cid;


--
-- Name: aggregator_category_feed; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.aggregator_category_feed (
    fid integer DEFAULT 0 NOT NULL,
    cid integer DEFAULT 0 NOT NULL
);


ALTER TABLE public.aggregator_category_feed OWNER TO mt;

--
-- Name: aggregator_category_item; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.aggregator_category_item (
    iid integer DEFAULT 0 NOT NULL,
    cid integer DEFAULT 0 NOT NULL
);


ALTER TABLE public.aggregator_category_item OWNER TO mt;

--
-- Name: aggregator_feed; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.aggregator_feed (
    fid integer NOT NULL,
    title character varying(255) DEFAULT ''::character varying NOT NULL,
    url character varying(255) DEFAULT ''::character varying NOT NULL,
    refresh integer DEFAULT 0 NOT NULL,
    checked integer DEFAULT 0 NOT NULL,
    link character varying(255) DEFAULT ''::character varying NOT NULL,
    description text NOT NULL,
    image text NOT NULL,
    etag character varying(255) DEFAULT ''::character varying NOT NULL,
    modified integer DEFAULT 0 NOT NULL,
    block smallint DEFAULT 0 NOT NULL
);


ALTER TABLE public.aggregator_feed OWNER TO mt;

--
-- Name: aggregator_feed_fid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.aggregator_feed_fid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.aggregator_feed_fid_seq OWNER TO mt;

--
-- Name: aggregator_feed_fid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.aggregator_feed_fid_seq OWNED BY public.aggregator_feed.fid;


--
-- Name: aggregator_item; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.aggregator_item (
    iid integer NOT NULL,
    fid integer DEFAULT 0 NOT NULL,
    title character varying(255) DEFAULT ''::character varying NOT NULL,
    link character varying(255) DEFAULT ''::character varying NOT NULL,
    author character varying(255) DEFAULT ''::character varying NOT NULL,
    description text NOT NULL,
    "timestamp" integer,
    guid character varying(255)
);


ALTER TABLE public.aggregator_item OWNER TO mt;

--
-- Name: aggregator_item_iid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.aggregator_item_iid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.aggregator_item_iid_seq OWNER TO mt;

--
-- Name: aggregator_item_iid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.aggregator_item_iid_seq OWNED BY public.aggregator_item.iid;


--
-- Name: authmap; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.authmap (
    aid integer NOT NULL,
    uid integer DEFAULT 0 NOT NULL,
    authname character varying(128) DEFAULT ''::character varying NOT NULL,
    module character varying(128) DEFAULT ''::character varying NOT NULL,
    CONSTRAINT authmap_aid_check CHECK ((aid >= 0))
);


ALTER TABLE public.authmap OWNER TO mt;

--
-- Name: authmap_aid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.authmap_aid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.authmap_aid_seq OWNER TO mt;

--
-- Name: authmap_aid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.authmap_aid_seq OWNED BY public.authmap.aid;


--
-- Name: autoload_registry; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.autoload_registry (
    name character varying(255) DEFAULT ''::character varying NOT NULL,
    type character varying(9) DEFAULT ''::character varying NOT NULL,
    filename character varying(255) NOT NULL,
    module character varying(255) DEFAULT ''::character varying NOT NULL,
    weight integer DEFAULT 0 NOT NULL
);


ALTER TABLE public.autoload_registry OWNER TO mt;

--
-- Name: autoload_registry_file; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.autoload_registry_file (
    filename character varying(255) NOT NULL,
    hash character varying(64) NOT NULL
);


ALTER TABLE public.autoload_registry_file OWNER TO mt;

--
-- Name: batch; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.batch (
    bid integer NOT NULL,
    token character varying(64) NOT NULL,
    "timestamp" integer NOT NULL,
    batch text,
    CONSTRAINT batch_bid_check CHECK ((bid >= 0))
);


ALTER TABLE public.batch OWNER TO mt;

--
-- Name: batch_bid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.batch_bid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.batch_bid_seq OWNER TO mt;

--
-- Name: batch_bid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.batch_bid_seq OWNED BY public.batch.bid;


--
-- Name: blocks; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.blocks (
    bid integer NOT NULL,
    module character varying(64) DEFAULT ''::character varying NOT NULL,
    delta character varying(32) DEFAULT '0'::character varying NOT NULL,
    theme character varying(64) DEFAULT ''::character varying NOT NULL,
    status smallint DEFAULT 0 NOT NULL,
    weight smallint DEFAULT 0 NOT NULL,
    region character varying(64) DEFAULT ''::character varying NOT NULL,
    custom smallint DEFAULT 0 NOT NULL,
    throttle smallint DEFAULT 0 NOT NULL,
    visibility smallint DEFAULT 0 NOT NULL,
    pages text NOT NULL,
    title character varying(64) DEFAULT ''::character varying NOT NULL,
    cache smallint DEFAULT 1 NOT NULL
);


ALTER TABLE public.blocks OWNER TO mt;

--
-- Name: blocks_bid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.blocks_bid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.blocks_bid_seq OWNER TO mt;

--
-- Name: blocks_bid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.blocks_bid_seq OWNED BY public.blocks.bid;


--
-- Name: blocks_roles; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.blocks_roles (
    module character varying(64) NOT NULL,
    delta character varying(32) NOT NULL,
    rid public.int_unsigned NOT NULL
);


ALTER TABLE public.blocks_roles OWNER TO mt;

--
-- Name: boxes; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.boxes (
    bid integer NOT NULL,
    body text,
    info character varying(128) DEFAULT ''::character varying NOT NULL,
    format smallint DEFAULT 0 NOT NULL,
    CONSTRAINT boxes_bid_check CHECK ((bid >= 0))
);


ALTER TABLE public.boxes OWNER TO mt;

--
-- Name: boxes_bid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.boxes_bid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.boxes_bid_seq OWNER TO mt;

--
-- Name: boxes_bid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.boxes_bid_seq OWNED BY public.boxes.bid;


--
-- Name: cache; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.cache (
    cid character varying(255) DEFAULT ''::character varying NOT NULL,
    data bytea,
    expire integer DEFAULT 0 NOT NULL,
    created integer DEFAULT 0 NOT NULL,
    headers text,
    serialized smallint DEFAULT 0 NOT NULL
);


ALTER TABLE public.cache OWNER TO mt;

--
-- Name: cache_block; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.cache_block (
    cid character varying(255) DEFAULT ''::character varying NOT NULL,
    data bytea,
    expire integer DEFAULT 0 NOT NULL,
    created integer DEFAULT 0 NOT NULL,
    headers text,
    serialized smallint DEFAULT 0 NOT NULL
);


ALTER TABLE public.cache_block OWNER TO mt;

--
-- Name: cache_filter; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.cache_filter (
    cid character varying(255) DEFAULT ''::character varying NOT NULL,
    data bytea,
    expire integer DEFAULT 0 NOT NULL,
    created integer DEFAULT 0 NOT NULL,
    headers text,
    serialized smallint DEFAULT 0 NOT NULL
);


ALTER TABLE public.cache_filter OWNER TO mt;

--
-- Name: cache_form; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.cache_form (
    cid character varying(255) DEFAULT ''::character varying NOT NULL,
    data bytea,
    expire integer DEFAULT 0 NOT NULL,
    created integer DEFAULT 0 NOT NULL,
    headers text,
    serialized smallint DEFAULT 0 NOT NULL
);


ALTER TABLE public.cache_form OWNER TO mt;

--
-- Name: cache_menu; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.cache_menu (
    cid character varying(255) DEFAULT ''::character varying NOT NULL,
    data bytea,
    expire integer DEFAULT 0 NOT NULL,
    created integer DEFAULT 0 NOT NULL,
    headers text,
    serialized smallint DEFAULT 0 NOT NULL
);


ALTER TABLE public.cache_menu OWNER TO mt;

--
-- Name: cache_page; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.cache_page (
    cid character varying(255) DEFAULT ''::character varying NOT NULL,
    data bytea,
    expire integer DEFAULT 0 NOT NULL,
    created integer DEFAULT 0 NOT NULL,
    headers text,
    serialized smallint DEFAULT 0 NOT NULL
);


ALTER TABLE public.cache_page OWNER TO mt;

--
-- Name: cache_update; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.cache_update (
    cid character varying(255) DEFAULT ''::character varying NOT NULL,
    data bytea,
    expire integer DEFAULT 0 NOT NULL,
    created integer DEFAULT 0 NOT NULL,
    headers text,
    serialized smallint DEFAULT 0 NOT NULL
);


ALTER TABLE public.cache_update OWNER TO mt;

--
-- Name: comments; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.comments (
    cid integer NOT NULL,
    pid integer DEFAULT 0 NOT NULL,
    nid integer DEFAULT 0 NOT NULL,
    uid integer DEFAULT 0 NOT NULL,
    subject character varying(64) DEFAULT ''::character varying NOT NULL,
    comment text NOT NULL,
    hostname character varying(128) DEFAULT ''::character varying NOT NULL,
    "timestamp" integer DEFAULT 0 NOT NULL,
    status public.smallint_unsigned DEFAULT 0 NOT NULL,
    format smallint DEFAULT 0 NOT NULL,
    thread character varying(255) NOT NULL,
    name character varying(60),
    mail character varying(64),
    homepage character varying(255)
);


ALTER TABLE public.comments OWNER TO mt;

--
-- Name: comments_cid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.comments_cid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.comments_cid_seq OWNER TO mt;

--
-- Name: comments_cid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.comments_cid_seq OWNED BY public.comments.cid;


--
-- Name: ctools_css_cache; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.ctools_css_cache (
    cid character varying(128) NOT NULL,
    filename character varying(255),
    css text,
    filter smallint
);


ALTER TABLE public.ctools_css_cache OWNER TO mt;

--
-- Name: ctools_object_cache; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.ctools_object_cache (
    sid character varying(64) NOT NULL,
    name character varying(128) NOT NULL,
    obj character varying(32) NOT NULL,
    updated integer DEFAULT 0 NOT NULL,
    data text,
    CONSTRAINT ctools_object_cache_updated_check CHECK ((updated >= 0))
);


ALTER TABLE public.ctools_object_cache OWNER TO mt;

--
-- Name: devel_queries; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.devel_queries (
    qid integer NOT NULL,
    function character varying(255) DEFAULT ''::character varying NOT NULL,
    query text NOT NULL,
    hash character varying(255) DEFAULT ''::character varying NOT NULL
);


ALTER TABLE public.devel_queries OWNER TO mt;

--
-- Name: devel_queries_qid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.devel_queries_qid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.devel_queries_qid_seq OWNER TO mt;

--
-- Name: devel_queries_qid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.devel_queries_qid_seq OWNED BY public.devel_queries.qid;


--
-- Name: devel_times; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.devel_times (
    tid integer NOT NULL,
    qid integer DEFAULT 0 NOT NULL,
    "time" real
);


ALTER TABLE public.devel_times OWNER TO mt;

--
-- Name: devel_times_tid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.devel_times_tid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.devel_times_tid_seq OWNER TO mt;

--
-- Name: devel_times_tid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.devel_times_tid_seq OWNED BY public.devel_times.tid;


--
-- Name: files; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.files (
    fid integer NOT NULL,
    uid public.int_unsigned DEFAULT 0 NOT NULL,
    filename character varying(255) DEFAULT ''::character varying NOT NULL,
    filepath character varying(255) DEFAULT ''::character varying NOT NULL,
    filemime character varying(255) DEFAULT ''::character varying NOT NULL,
    filesize public.int_unsigned DEFAULT 0 NOT NULL,
    status integer DEFAULT 0 NOT NULL,
    "timestamp" public.int_unsigned DEFAULT 0 NOT NULL,
    CONSTRAINT files_fid_check CHECK ((fid >= 0))
);


ALTER TABLE public.files OWNER TO mt;

--
-- Name: files_fid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.files_fid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.files_fid_seq OWNER TO mt;

--
-- Name: files_fid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.files_fid_seq OWNED BY public.files.fid;


--
-- Name: filter_formats; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.filter_formats (
    format integer NOT NULL,
    name character varying(255) DEFAULT ''::character varying NOT NULL,
    roles character varying(255) DEFAULT ''::character varying NOT NULL,
    cache smallint DEFAULT 0 NOT NULL
);


ALTER TABLE public.filter_formats OWNER TO mt;

--
-- Name: filter_formats_format_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.filter_formats_format_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.filter_formats_format_seq OWNER TO mt;

--
-- Name: filter_formats_format_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.filter_formats_format_seq OWNED BY public.filter_formats.format;


--
-- Name: filters; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.filters (
    fid integer NOT NULL,
    format integer DEFAULT 0 NOT NULL,
    module character varying(64) DEFAULT ''::character varying NOT NULL,
    delta smallint DEFAULT 0 NOT NULL,
    weight smallint DEFAULT 0 NOT NULL
);


ALTER TABLE public.filters OWNER TO mt;

--
-- Name: filters_fid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.filters_fid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.filters_fid_seq OWNER TO mt;

--
-- Name: filters_fid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.filters_fid_seq OWNED BY public.filters.fid;


--
-- Name: flood; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.flood (
    fid integer NOT NULL,
    event character varying(64) DEFAULT ''::character varying NOT NULL,
    hostname character varying(128) DEFAULT ''::character varying NOT NULL,
    "timestamp" integer DEFAULT 0 NOT NULL
);


ALTER TABLE public.flood OWNER TO mt;

--
-- Name: flood_fid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.flood_fid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.flood_fid_seq OWNER TO mt;

--
-- Name: flood_fid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.flood_fid_seq OWNED BY public.flood.fid;


--
-- Name: forum; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.forum (
    nid integer DEFAULT 0 NOT NULL,
    vid integer DEFAULT 0 NOT NULL,
    tid integer DEFAULT 0 NOT NULL,
    CONSTRAINT forum_nid_check CHECK ((nid >= 0)),
    CONSTRAINT forum_tid_check CHECK ((tid >= 0)),
    CONSTRAINT forum_vid_check CHECK ((vid >= 0))
);


ALTER TABLE public.forum OWNER TO mt;

--
-- Name: history; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.history (
    uid integer DEFAULT 0 NOT NULL,
    nid integer DEFAULT 0 NOT NULL,
    "timestamp" integer DEFAULT 0 NOT NULL
);


ALTER TABLE public.history OWNER TO mt;

--
-- Name: imce_files; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.imce_files (
    fid integer DEFAULT 0 NOT NULL,
    CONSTRAINT imce_files_fid_check CHECK ((fid >= 0))
);


ALTER TABLE public.imce_files OWNER TO mt;

--
-- Name: languages; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.languages (
    language character varying(12) DEFAULT ''::character varying NOT NULL,
    name character varying(64) DEFAULT ''::character varying NOT NULL,
    native character varying(64) DEFAULT ''::character varying NOT NULL,
    direction integer DEFAULT 0 NOT NULL,
    enabled integer DEFAULT 0 NOT NULL,
    plurals integer DEFAULT 0 NOT NULL,
    formula character varying(128) DEFAULT ''::character varying NOT NULL,
    domain character varying(128) DEFAULT ''::character varying NOT NULL,
    prefix character varying(128) DEFAULT ''::character varying NOT NULL,
    weight integer DEFAULT 0 NOT NULL,
    javascript character varying(32) DEFAULT ''::character varying NOT NULL
);


ALTER TABLE public.languages OWNER TO mt;

--
-- Name: locales_source; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.locales_source (
    lid integer NOT NULL,
    location character varying(255) DEFAULT ''::character varying NOT NULL,
    textgroup character varying(255) DEFAULT 'default'::character varying NOT NULL,
    source text NOT NULL,
    version character varying(20) DEFAULT 'none'::character varying NOT NULL
);


ALTER TABLE public.locales_source OWNER TO mt;

--
-- Name: locales_source_lid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.locales_source_lid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.locales_source_lid_seq OWNER TO mt;

--
-- Name: locales_source_lid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.locales_source_lid_seq OWNED BY public.locales_source.lid;


--
-- Name: locales_target; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.locales_target (
    lid integer DEFAULT 0 NOT NULL,
    translation text NOT NULL,
    language character varying(12) DEFAULT ''::character varying NOT NULL,
    plid integer DEFAULT 0 NOT NULL,
    plural integer DEFAULT 0 NOT NULL
);


ALTER TABLE public.locales_target OWNER TO mt;

--
-- Name: menu_custom; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.menu_custom (
    menu_name character varying(32) DEFAULT ''::character varying NOT NULL,
    title character varying(255) DEFAULT ''::character varying NOT NULL,
    description text
);


ALTER TABLE public.menu_custom OWNER TO mt;

--
-- Name: menu_links; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.menu_links (
    menu_name character varying(32) DEFAULT ''::character varying NOT NULL,
    mlid integer NOT NULL,
    plid public.int_unsigned DEFAULT 0 NOT NULL,
    link_path character varying(255) DEFAULT ''::character varying NOT NULL,
    router_path character varying(255) DEFAULT ''::character varying NOT NULL,
    link_title character varying(255) DEFAULT ''::character varying NOT NULL,
    options text,
    module character varying(255) DEFAULT 'system'::character varying NOT NULL,
    hidden smallint DEFAULT 0 NOT NULL,
    external smallint DEFAULT 0 NOT NULL,
    has_children smallint DEFAULT 0 NOT NULL,
    expanded smallint DEFAULT 0 NOT NULL,
    weight integer DEFAULT 0 NOT NULL,
    depth smallint DEFAULT 0 NOT NULL,
    customized smallint DEFAULT 0 NOT NULL,
    p1 public.int_unsigned DEFAULT 0 NOT NULL,
    p2 public.int_unsigned DEFAULT 0 NOT NULL,
    p3 public.int_unsigned DEFAULT 0 NOT NULL,
    p4 public.int_unsigned DEFAULT 0 NOT NULL,
    p5 public.int_unsigned DEFAULT 0 NOT NULL,
    p6 public.int_unsigned DEFAULT 0 NOT NULL,
    p7 public.int_unsigned DEFAULT 0 NOT NULL,
    p8 public.int_unsigned DEFAULT 0 NOT NULL,
    p9 public.int_unsigned DEFAULT 0 NOT NULL,
    updated smallint DEFAULT 0 NOT NULL,
    CONSTRAINT menu_links_mlid_check CHECK ((mlid >= 0))
);


ALTER TABLE public.menu_links OWNER TO mt;

--
-- Name: menu_links_mlid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.menu_links_mlid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.menu_links_mlid_seq OWNER TO mt;

--
-- Name: menu_links_mlid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.menu_links_mlid_seq OWNED BY public.menu_links.mlid;


--
-- Name: menu_router; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.menu_router (
    path character varying(255) DEFAULT ''::character varying NOT NULL,
    access_callback character varying(255) DEFAULT ''::character varying NOT NULL,
    access_arguments text,
    page_callback character varying(255) DEFAULT ''::character varying NOT NULL,
    page_arguments text,
    fit integer DEFAULT 0 NOT NULL,
    number_parts smallint DEFAULT 0 NOT NULL,
    tab_parent character varying(255) DEFAULT ''::character varying NOT NULL,
    tab_root character varying(255) DEFAULT ''::character varying NOT NULL,
    title character varying(255) DEFAULT ''::character varying NOT NULL,
    title_callback character varying(255) DEFAULT ''::character varying NOT NULL,
    title_arguments character varying(255) DEFAULT ''::character varying NOT NULL,
    type integer DEFAULT 0 NOT NULL,
    block_callback character varying(255) DEFAULT ''::character varying NOT NULL,
    description text NOT NULL,
    "position" character varying(255) DEFAULT ''::character varying NOT NULL,
    weight integer DEFAULT 0 NOT NULL,
    file text,
    load_functions text NOT NULL,
    to_arg_functions text NOT NULL
);


ALTER TABLE public.menu_router OWNER TO mt;

--
-- Name: mischungxl_artist_nodes; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.mischungxl_artist_nodes (
    nid integer DEFAULT 0 NOT NULL,
    name character varying(255) DEFAULT ''::character varying NOT NULL,
    aliases character varying(255)[] NOT NULL,
    country character varying(255),
    lastfm_artistinfo text DEFAULT ''::text,
    lastfm_artistname character varying(255) DEFAULT ''::character varying,
    lastfm_artistinfo_timestamp integer,
    djid integer NOT NULL,
    artisttype character varying(11) DEFAULT 'normal'::character varying,
    lastfm_errorcount smallint DEFAULT 0 NOT NULL,
    lastfm_nexttry integer,
    lastfm_errors text[] DEFAULT ARRAY[]::text[] NOT NULL,
    lastfm_img_local boolean DEFAULT false NOT NULL
);


ALTER TABLE public.mischungxl_artist_nodes OWNER TO mt;

--
-- Name: mischungxl_artist_nodes_djid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.mischungxl_artist_nodes_djid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.mischungxl_artist_nodes_djid_seq OWNER TO mt;

--
-- Name: mischungxl_artist_nodes_djid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.mischungxl_artist_nodes_djid_seq OWNED BY public.mischungxl_artist_nodes.djid;


--
-- Name: mischungxl_bookmarks; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.mischungxl_bookmarks (
    id integer NOT NULL,
    uid integer NOT NULL,
    nid integer NOT NULL,
    "timestamp" integer NOT NULL
);


ALTER TABLE public.mischungxl_bookmarks OWNER TO mt;

--
-- Name: mischungxl_bookmarks_id_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.mischungxl_bookmarks_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.mischungxl_bookmarks_id_seq OWNER TO mt;

--
-- Name: mischungxl_bookmarks_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.mischungxl_bookmarks_id_seq OWNED BY public.mischungxl_bookmarks.id;


--
-- Name: mischungxl_downloader_setpage; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.mischungxl_downloader_setpage (
    id integer NOT NULL,
    created_timestamp integer,
    set_timestamp integer,
    name_original text,
    name_date_stripped text,
    name text,
    name_releasegroups_stripped text,
    link text,
    done boolean
);


ALTER TABLE public.mischungxl_downloader_setpage OWNER TO mt;

--
-- Name: mischungxl_downloader_setpage_id_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.mischungxl_downloader_setpage_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.mischungxl_downloader_setpage_id_seq OWNER TO mt;

--
-- Name: mischungxl_downloader_setpage_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.mischungxl_downloader_setpage_id_seq OWNED BY public.mischungxl_downloader_setpage.id;


--
-- Name: mischungxl_filter; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.mischungxl_filter (
    filterid integer NOT NULL,
    uid integer NOT NULL,
    filtername text,
    is_preset boolean,
    titlesearch text,
    exclude_titlesearch text,
    include_tags integer[],
    exclude_tags integer[],
    include_tags_exclude boolean,
    artistnids integer[],
    uploaders integer[],
    mode integer,
    bookmarked boolean,
    lastheard boolean,
    notheard boolean,
    notvoted boolean,
    score boolean,
    myvotes integer[],
    entriesperartist integer,
    ignore_entries_from_artists_voted_last_x_days integer,
    ignore_entries_from_artists_listened_last_x_days integer
);


ALTER TABLE public.mischungxl_filter OWNER TO mt;

--
-- Name: mischungxl_filter_filterid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.mischungxl_filter_filterid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.mischungxl_filter_filterid_seq OWNER TO mt;

--
-- Name: mischungxl_filter_filterid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.mischungxl_filter_filterid_seq OWNED BY public.mischungxl_filter.filterid;


--
-- Name: mischungxl_grabber_bestdjmix_bdm_mapping; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.mischungxl_grabber_bestdjmix_bdm_mapping (
    id integer NOT NULL,
    bdmid character varying NOT NULL,
    title character varying NOT NULL,
    source text DEFAULT ''::text
);


ALTER TABLE public.mischungxl_grabber_bestdjmix_bdm_mapping OWNER TO mt;

--
-- Name: mischungxl_grabber_bestdjmix_bdm_mapping_id_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.mischungxl_grabber_bestdjmix_bdm_mapping_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.mischungxl_grabber_bestdjmix_bdm_mapping_id_seq OWNER TO mt;

--
-- Name: mischungxl_grabber_bestdjmix_bdm_mapping_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.mischungxl_grabber_bestdjmix_bdm_mapping_id_seq OWNED BY public.mischungxl_grabber_bestdjmix_bdm_mapping.id;


--
-- Name: mischungxl_listening; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.mischungxl_listening (
    id integer NOT NULL,
    uid integer NOT NULL,
    nid integer NOT NULL,
    useragent character varying(255),
    "timestamp" integer NOT NULL
);


ALTER TABLE public.mischungxl_listening OWNER TO mt;

--
-- Name: mischungxl_listening_2_id_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.mischungxl_listening_2_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.mischungxl_listening_2_id_seq OWNER TO mt;

--
-- Name: mischungxl_listening_2_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.mischungxl_listening_2_id_seq OWNED BY public.mischungxl_listening.id;


--
-- Name: mischungxl_listening_log; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.mischungxl_listening_log (
    id integer NOT NULL,
    uid integer NOT NULL,
    nid integer NOT NULL,
    useragent character varying(255),
    "timestamp" integer NOT NULL
);


ALTER TABLE public.mischungxl_listening_log OWNER TO mt;

--
-- Name: mischungxl_listening_id_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.mischungxl_listening_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.mischungxl_listening_id_seq OWNER TO mt;

--
-- Name: mischungxl_listening_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.mischungxl_listening_id_seq OWNED BY public.mischungxl_listening_log.id;


--
-- Name: mischungxl_nodes; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.mischungxl_nodes (
    nid integer DEFAULT 0 NOT NULL,
    setcreated integer,
    dj public.int_unsigned,
    fulltitle character varying(255) DEFAULT ''::character varying NOT NULL,
    tagged boolean DEFAULT false NOT NULL,
    taxonomy_by_dj boolean DEFAULT true,
    source text DEFAULT ''::text,
    mxltype text DEFAULT ''::text,
    artistnids integer[],
    need_update boolean DEFAULT true,
    artistdetection_disabled smallint DEFAULT 0 NOT NULL,
    replacetitle character varying(255) DEFAULT ''::character varying
);


ALTER TABLE public.mischungxl_nodes OWNER TO mt;

--
-- Name: mischungxl_nodes_tracks; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.mischungxl_nodes_tracks (
    nid integer NOT NULL,
    filesize integer NOT NULL,
    mp3duration integer NOT NULL,
    mp3frequency integer NOT NULL,
    mp3bitrate integer DEFAULT 0 NOT NULL,
    mp3mode character varying(64) DEFAULT NULL::character varying,
    artists character varying(255),
    title character varying(255),
    filemd5 character varying(255) DEFAULT NULL::character varying,
    downloadfilename character varying(255),
    pos integer DEFAULT 0 NOT NULL,
    filepathrelative text DEFAULT ''::text NOT NULL,
    filestorage integer DEFAULT 1 NOT NULL
);


ALTER TABLE public.mischungxl_nodes_tracks OWNER TO mt;

--
-- Name: mischungxl_scores; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.mischungxl_scores (
    nid integer NOT NULL,
    uid integer NOT NULL,
    "timestamp" integer NOT NULL,
    score smallint[] NOT NULL
);


ALTER TABLE public.mischungxl_scores OWNER TO mt;

--
-- Name: mischungxl_term_artist_artist; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.mischungxl_term_artist_artist (
    nid_src integer NOT NULL,
    nid_dst integer NOT NULL,
    match double precision NOT NULL,
    last_update integer NOT NULL
);


ALTER TABLE public.mischungxl_term_artist_artist OWNER TO mt;

--
-- Name: mischungxl_user_settings; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.mischungxl_user_settings (
    id integer NOT NULL,
    uid integer NOT NULL,
    name text NOT NULL,
    value text
);


ALTER TABLE public.mischungxl_user_settings OWNER TO mt;

--
-- Name: mischungxl_user_settings_id_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.mischungxl_user_settings_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.mischungxl_user_settings_id_seq OWNER TO mt;

--
-- Name: mischungxl_user_settings_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.mischungxl_user_settings_id_seq OWNED BY public.mischungxl_user_settings.id;


--
-- Name: node; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.node (
    nid integer NOT NULL,
    vid public.int_unsigned DEFAULT 0 NOT NULL,
    type character varying(32) DEFAULT ''::character varying NOT NULL,
    language character varying(12) DEFAULT ''::character varying NOT NULL,
    title character varying(255) DEFAULT ''::character varying NOT NULL,
    uid integer DEFAULT 0 NOT NULL,
    status integer DEFAULT 1 NOT NULL,
    created integer DEFAULT 0 NOT NULL,
    changed integer DEFAULT 0 NOT NULL,
    comment integer DEFAULT 0 NOT NULL,
    promote integer DEFAULT 0 NOT NULL,
    moderate integer DEFAULT 0 NOT NULL,
    sticky integer DEFAULT 0 NOT NULL,
    tnid public.int_unsigned DEFAULT 0 NOT NULL,
    translate integer DEFAULT 0 NOT NULL,
    CONSTRAINT node_nid_check CHECK ((nid >= 0))
);


ALTER TABLE public.node OWNER TO mt;

--
-- Name: node_access; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.node_access (
    nid public.int_unsigned DEFAULT 0 NOT NULL,
    gid public.int_unsigned DEFAULT 0 NOT NULL,
    realm character varying(255) DEFAULT ''::character varying NOT NULL,
    grant_view public.smallint_unsigned DEFAULT 0 NOT NULL,
    grant_update public.smallint_unsigned DEFAULT 0 NOT NULL,
    grant_delete public.smallint_unsigned DEFAULT 0 NOT NULL
);


ALTER TABLE public.node_access OWNER TO mt;

--
-- Name: node_comment_statistics; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.node_comment_statistics (
    nid public.int_unsigned DEFAULT 0 NOT NULL,
    last_comment_timestamp integer DEFAULT 0 NOT NULL,
    last_comment_name character varying(60),
    last_comment_uid integer DEFAULT 0 NOT NULL,
    comment_count public.int_unsigned DEFAULT 0 NOT NULL
);


ALTER TABLE public.node_comment_statistics OWNER TO mt;

--
-- Name: node_counter; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.node_counter (
    nid integer DEFAULT 0 NOT NULL,
    totalcount public.bigint_unsigned DEFAULT 0 NOT NULL,
    daycount public.int_unsigned DEFAULT 0 NOT NULL,
    "timestamp" public.int_unsigned DEFAULT 0 NOT NULL
);


ALTER TABLE public.node_counter OWNER TO mt;

--
-- Name: node_nid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.node_nid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.node_nid_seq OWNER TO mt;

--
-- Name: node_nid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.node_nid_seq OWNED BY public.node.nid;


--
-- Name: node_revisions; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.node_revisions (
    nid public.int_unsigned DEFAULT 0 NOT NULL,
    vid integer NOT NULL,
    uid integer DEFAULT 0 NOT NULL,
    title character varying(255) DEFAULT ''::character varying NOT NULL,
    body text NOT NULL,
    teaser text NOT NULL,
    log text NOT NULL,
    "timestamp" integer DEFAULT 0 NOT NULL,
    format integer DEFAULT 0 NOT NULL,
    CONSTRAINT node_revisions_vid_check CHECK ((vid >= 0))
);


ALTER TABLE public.node_revisions OWNER TO mt;

--
-- Name: node_revisions_vid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.node_revisions_vid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.node_revisions_vid_seq OWNER TO mt;

--
-- Name: node_revisions_vid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.node_revisions_vid_seq OWNED BY public.node_revisions.vid;


--
-- Name: node_type; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.node_type (
    type character varying(32) NOT NULL,
    name character varying(255) DEFAULT ''::character varying NOT NULL,
    module character varying(255) NOT NULL,
    description text NOT NULL,
    help text NOT NULL,
    has_title public.smallint_unsigned NOT NULL,
    title_label character varying(255) DEFAULT ''::character varying NOT NULL,
    has_body public.smallint_unsigned NOT NULL,
    body_label character varying(255) DEFAULT ''::character varying NOT NULL,
    min_word_count public.smallint_unsigned NOT NULL,
    custom smallint DEFAULT 0 NOT NULL,
    modified smallint DEFAULT 0 NOT NULL,
    locked smallint DEFAULT 0 NOT NULL,
    orig_type character varying(255) DEFAULT ''::character varying NOT NULL
);


ALTER TABLE public.node_type OWNER TO mt;

--
-- Name: nodevote; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.nodevote (
    uid integer NOT NULL,
    nid integer NOT NULL,
    vote integer NOT NULL,
    "timestamp" integer NOT NULL
);


ALTER TABLE public.nodevote OWNER TO mt;

--
-- Name: path_redirect; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.path_redirect (
    rid integer NOT NULL,
    source character varying(255) NOT NULL,
    redirect character varying(255) NOT NULL,
    query character varying(255),
    fragment character varying(50),
    language character varying(12) DEFAULT ''::character varying NOT NULL,
    type smallint NOT NULL,
    last_used public.int_unsigned DEFAULT 0 NOT NULL
);


ALTER TABLE public.path_redirect OWNER TO mt;

--
-- Name: path_redirect_rid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.path_redirect_rid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.path_redirect_rid_seq OWNER TO mt;

--
-- Name: path_redirect_rid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.path_redirect_rid_seq OWNED BY public.path_redirect.rid;


--
-- Name: permission; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.permission (
    pid integer NOT NULL,
    rid public.int_unsigned DEFAULT 0 NOT NULL,
    perm text,
    tid public.int_unsigned DEFAULT 0 NOT NULL
);


ALTER TABLE public.permission OWNER TO mt;

--
-- Name: permission_pid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.permission_pid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.permission_pid_seq OWNER TO mt;

--
-- Name: permission_pid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.permission_pid_seq OWNED BY public.permission.pid;


--
-- Name: role; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.role (
    rid integer NOT NULL,
    name character varying(64) DEFAULT ''::character varying NOT NULL,
    CONSTRAINT role_rid_check CHECK ((rid >= 0))
);


ALTER TABLE public.role OWNER TO mt;

--
-- Name: role_rid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.role_rid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.role_rid_seq OWNER TO mt;

--
-- Name: role_rid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.role_rid_seq OWNED BY public.role.rid;


--
-- Name: semaphore; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.semaphore (
    name character varying(255) DEFAULT ''::character varying NOT NULL,
    value character varying(255) DEFAULT ''::character varying NOT NULL,
    expire double precision NOT NULL
);


ALTER TABLE public.semaphore OWNER TO mt;

--
-- Name: services_endpoint; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.services_endpoint (
    eid integer NOT NULL,
    name character varying(255) NOT NULL,
    server character varying(32) NOT NULL,
    path character varying(255) NOT NULL,
    authentication text NOT NULL,
    server_settings bytea NOT NULL,
    resources text NOT NULL,
    debug integer DEFAULT 0 NOT NULL,
    CONSTRAINT services_endpoint_eid_check CHECK ((eid >= 0))
);


ALTER TABLE public.services_endpoint OWNER TO mt;

--
-- Name: services_endpoint_eid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.services_endpoint_eid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.services_endpoint_eid_seq OWNER TO mt;

--
-- Name: services_endpoint_eid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.services_endpoint_eid_seq OWNED BY public.services_endpoint.eid;


--
-- Name: sessions; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.sessions (
    uid public.int_unsigned NOT NULL,
    sid character varying(64) DEFAULT ''::character varying NOT NULL,
    hostname character varying(128) DEFAULT ''::character varying NOT NULL,
    "timestamp" integer DEFAULT 0 NOT NULL,
    cache integer DEFAULT 0 NOT NULL,
    session bytea
);


ALTER TABLE public.sessions OWNER TO mt;

--
-- Name: sys_dbpatchlevel; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.sys_dbpatchlevel (
    pname character varying NOT NULL,
    precondition character varying,
    patchtime timestamp without time zone DEFAULT now()
);


ALTER TABLE public.sys_dbpatchlevel OWNER TO mt;

--
-- Name: system; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.system (
    filename character varying(255) DEFAULT ''::character varying NOT NULL,
    name character varying(255) DEFAULT ''::character varying NOT NULL,
    type character varying(255) DEFAULT ''::character varying NOT NULL,
    owner character varying(255) DEFAULT ''::character varying NOT NULL,
    status integer DEFAULT 0 NOT NULL,
    throttle smallint DEFAULT 0 NOT NULL,
    bootstrap integer DEFAULT 0 NOT NULL,
    schema_version smallint DEFAULT '-1'::integer NOT NULL,
    weight integer DEFAULT 0 NOT NULL,
    info text
);


ALTER TABLE public.system OWNER TO mt;

--
-- Name: term_data; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.term_data (
    tid integer NOT NULL,
    vid public.int_unsigned DEFAULT 0 NOT NULL,
    name character varying(255) DEFAULT ''::character varying NOT NULL,
    description text,
    weight smallint DEFAULT 0 NOT NULL,
    CONSTRAINT term_data_tid_check CHECK ((tid >= 0))
);


ALTER TABLE public.term_data OWNER TO mt;

--
-- Name: term_data_tid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.term_data_tid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.term_data_tid_seq OWNER TO mt;

--
-- Name: term_data_tid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.term_data_tid_seq OWNED BY public.term_data.tid;


--
-- Name: term_hierarchy; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.term_hierarchy (
    tid public.int_unsigned DEFAULT 0 NOT NULL,
    parent public.int_unsigned DEFAULT 0 NOT NULL
);


ALTER TABLE public.term_hierarchy OWNER TO mt;

--
-- Name: term_node; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.term_node (
    nid public.int_unsigned DEFAULT 0 NOT NULL,
    vid public.int_unsigned DEFAULT 0 NOT NULL,
    tid public.int_unsigned DEFAULT 0 NOT NULL
);


ALTER TABLE public.term_node OWNER TO mt;

--
-- Name: term_relation; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.term_relation (
    trid integer NOT NULL,
    tid1 public.int_unsigned DEFAULT 0 NOT NULL,
    tid2 public.int_unsigned DEFAULT 0 NOT NULL
);


ALTER TABLE public.term_relation OWNER TO mt;

--
-- Name: term_relation_trid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.term_relation_trid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.term_relation_trid_seq OWNER TO mt;

--
-- Name: term_relation_trid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.term_relation_trid_seq OWNED BY public.term_relation.trid;


--
-- Name: term_synonym; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.term_synonym (
    tsid integer NOT NULL,
    tid public.int_unsigned DEFAULT 0 NOT NULL,
    name character varying(255) DEFAULT ''::character varying NOT NULL
);


ALTER TABLE public.term_synonym OWNER TO mt;

--
-- Name: term_synonym_tsid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.term_synonym_tsid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.term_synonym_tsid_seq OWNER TO mt;

--
-- Name: term_synonym_tsid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.term_synonym_tsid_seq OWNED BY public.term_synonym.tsid;


--
-- Name: tokenauth_tokens; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.tokenauth_tokens (
    uid integer NOT NULL,
    token character varying(50) NOT NULL
);


ALTER TABLE public.tokenauth_tokens OWNER TO mt;

--
-- Name: url_alias; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.url_alias (
    pid integer NOT NULL,
    src character varying(128) DEFAULT ''::character varying NOT NULL,
    dst character varying(128) DEFAULT ''::character varying NOT NULL,
    language character varying(12) DEFAULT ''::character varying NOT NULL,
    CONSTRAINT url_alias_pid_check CHECK ((pid >= 0))
);


ALTER TABLE public.url_alias OWNER TO mt;

--
-- Name: url_alias_pid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.url_alias_pid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.url_alias_pid_seq OWNER TO mt;

--
-- Name: url_alias_pid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.url_alias_pid_seq OWNED BY public.url_alias.pid;


--
-- Name: users; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.users (
    uid integer NOT NULL,
    name character varying(60) DEFAULT ''::character varying NOT NULL,
    pass character varying(32) DEFAULT ''::character varying NOT NULL,
    mail character varying(64) DEFAULT ''::character varying,
    mode smallint DEFAULT 0 NOT NULL,
    sort smallint DEFAULT 0,
    threshold smallint DEFAULT 0,
    theme character varying(255) DEFAULT ''::character varying NOT NULL,
    signature character varying(255) DEFAULT ''::character varying NOT NULL,
    created integer DEFAULT 0 NOT NULL,
    access integer DEFAULT 0 NOT NULL,
    login integer DEFAULT 0 NOT NULL,
    status smallint DEFAULT 0 NOT NULL,
    timezone character varying(8),
    language character varying(12) DEFAULT ''::character varying NOT NULL,
    picture character varying(255) DEFAULT ''::character varying NOT NULL,
    init character varying(64) DEFAULT ''::character varying,
    data text,
    signature_format smallint DEFAULT 0 NOT NULL,
    CONSTRAINT users_uid_check CHECK ((uid >= 0))
);


ALTER TABLE public.users OWNER TO mt;

--
-- Name: users_roles; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.users_roles (
    uid public.int_unsigned DEFAULT 0 NOT NULL,
    rid public.int_unsigned DEFAULT 0 NOT NULL
);


ALTER TABLE public.users_roles OWNER TO mt;

--
-- Name: users_uid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.users_uid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.users_uid_seq OWNER TO mt;

--
-- Name: users_uid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.users_uid_seq OWNED BY public.users.uid;


--
-- Name: variable; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.variable (
    name character varying(128) DEFAULT ''::character varying NOT NULL,
    value text NOT NULL
);


ALTER TABLE public.variable OWNER TO mt;

--
-- Name: view_mischungxl_dj_good_voted; Type: VIEW; Schema: public; Owner: mt
--

CREATE VIEW public.view_mischungxl_dj_good_voted AS
 WITH artistsgutesets AS (
         SELECT unnest(mn.artistnids) AS artistnid
           FROM (public.mischungxl_nodes mn
             JOIN public.nodevote nv ON ((mn.nid = nv.nid)))
          WHERE (nv.vote >= 3)
        )
 SELECT DISTINCT artistsgutesets.artistnid
   FROM (artistsgutesets
     JOIN public.node an ON ((an.nid = artistsgutesets.artistnid)))
  WHERE ((an.title)::text <> 'va'::text);


ALTER VIEW public.view_mischungxl_dj_good_voted OWNER TO mt;

--
-- Name: view_mischungxl_djrating; Type: VIEW; Schema: public; Owner: mt
--

CREATE VIEW public.view_mischungxl_djrating AS
 SELECT unnest(mn.artistnids) AS artistnid,
    nv.uid,
    nv.vote,
    (abs(('-3'::integer + nv.vote)) * ('-3'::integer + nv.vote)) AS rating
   FROM (public.mischungxl_nodes mn
     JOIN public.nodevote nv ON ((mn.nid = nv.nid)))
  WHERE (to_timestamp((nv."timestamp")::double precision) > (('now'::text)::date - '2 years'::interval));


ALTER VIEW public.view_mischungxl_djrating OWNER TO mt;

--
-- Name: view_mischungxl_files; Type: VIEW; Schema: public; Owner: mt
--

CREATE VIEW public.view_mischungxl_files AS
 SELECT (((( SELECT btrim(btrim(split_part(variable.value, ':'::text, 3), ';'::text), '"'::text) AS btrim
           FROM public.variable
          WHERE ((variable.name)::text = 'drupal_root'::text)) || '/'::text) ||
        CASE
            WHEN (t.filestorage = 1) THEN ( SELECT btrim(btrim(split_part(variable.value, ':'::text, 3), ';'::text), '"'::text) AS btrim
               FROM public.variable
              WHERE ((variable.name)::text = 'mischungxl_mp3dir'::text))
            ELSE ( SELECT btrim(btrim(split_part(variable.value, ':'::text, 3), ';'::text), '"'::text) AS btrim
               FROM public.variable
              WHERE ((variable.name)::text = ( SELECT ('mischungxl_storage_'::text || t.filestorage))))
        END) || t.filepathrelative) AS filename
   FROM ((public.mischungxl_nodes mn
     JOIN public.node n ON ((n.nid = mn.nid)))
     JOIN public.mischungxl_nodes_tracks t ON ((t.nid = mn.nid)))
  WHERE (n.status = 1);


ALTER VIEW public.view_mischungxl_files OWNER TO mt;

--
-- Name: view_mischungxl_nodes; Type: VIEW; Schema: public; Owner: mt
--

CREATE VIEW public.view_mischungxl_nodes AS
 SELECT n.nid,
    n.title,
    mn.fulltitle,
    mn.artistdetection_disabled,
    n.status,
    n.created,
    n.changed,
    n.uid,
    mn.setcreated,
    mn.artistnids,
    ( SELECT sum(t.mp3duration) AS sum
           FROM (public.mischungxl_nodes_tracks t
             JOIN public.mischungxl_nodes mn_1 USING (nid))
          WHERE (n.nid = mn_1.nid)) AS duration,
    ( SELECT count(*) AS count
           FROM (public.mischungxl_nodes_tracks t
             JOIN public.mischungxl_nodes mn_1 USING (nid))
          WHERE (n.nid = mn_1.nid)) AS trackcount,
    ( SELECT array_agg(td.tid) AS array_agg
           FROM (public.term_data td
             JOIN public.term_node tn USING (tid))
          WHERE ((tn.nid)::integer = mn.nid)) AS tids,
    ( SELECT count(nv.uid) AS count
           FROM public.nodevote nv
          WHERE (nv.nid = mn.nid)) AS votecount,
    ( SELECT avg(nv.vote) AS avg
           FROM public.nodevote nv
          WHERE (nv.nid = mn.nid)) AS avgvote,
    mn.tagged,
    mn.need_update
   FROM (public.mischungxl_nodes mn
     JOIN public.node n ON ((n.nid = mn.nid)));


ALTER VIEW public.view_mischungxl_nodes OWNER TO mt;

--
-- Name: view_mischungxl_nodes_with_myvote; Type: VIEW; Schema: public; Owner: mt
--

CREATE VIEW public.view_mischungxl_nodes_with_myvote AS
 SELECT n.nid,
    n.title,
    n.fulltitle,
    n.artistdetection_disabled,
    n.status,
    n.created,
    n.changed,
    n.uid,
    n.setcreated,
    n.artistnids,
    n.duration,
    n.tids,
    n.trackcount,
    n.votecount,
    n.avgvote,
    n.tagged,
    n.need_update,
    nv.uid AS voteuid,
    nv.vote,
    nv."timestamp" AS votetime
   FROM (public.view_mischungxl_nodes n
     LEFT JOIN public.nodevote nv ON ((n.nid = nv.nid)));


ALTER VIEW public.view_mischungxl_nodes_with_myvote OWNER TO mt;

--
-- Name: view_mischungxl_nids_good_voted; Type: VIEW; Schema: public; Owner: mt
--

CREATE VIEW public.view_mischungxl_nids_good_voted AS
 SELECT nid
   FROM public.view_mischungxl_nodes_with_myvote
  WHERE ((vote >= 3) AND (status = 1));


ALTER VIEW public.view_mischungxl_nids_good_voted OWNER TO mt;

--
-- Name: view_mischungxl_nodes_to_delete; Type: VIEW; Schema: public; Owner: mt
--

CREATE VIEW public.view_mischungxl_nodes_to_delete AS
 SELECT vmn.nid
   FROM (public.view_mischungxl_nodes vmn
     JOIN ( SELECT mn.nid,
                CASE
                    WHEN ((count(*) > 2) AND ((n.created)::double precision < date_part('epoch'::text, (now() - '21 days'::interval)))) THEN 100
                    ELSE 1
                END AS delpriority
           FROM ((public.mischungxl_nodes mn
             JOIN public.node n ON ((mn.nid = n.nid)))
             JOIN public.mischungxl_nodes_tracks t ON ((mn.nid = t.nid)))
          GROUP BY mn.nid, n.created) delpriority ON ((delpriority.nid = vmn.nid)))
  WHERE ((vmn.status = 1) AND (NOT (vmn.uid <> ALL (ARRAY[85, 171]))) AND (NOT (vmn.nid IN ( SELECT mischungxl_bookmarks.nid
           FROM public.mischungxl_bookmarks))) AND (NOT (vmn.nid IN ( SELECT view_mischungxl_nids_good_voted.nid
           FROM public.view_mischungxl_nids_good_voted))) AND ((vmn.artistnids IS NULL) OR (array_length(vmn.artistnids, 1) = 0) OR ((vmn.artistnids && ( SELECT array_agg(dgv.artistnid) AS array_agg
           FROM public.view_mischungxl_dj_good_voted dgv)) = false)))
  ORDER BY delpriority.delpriority DESC, vmn.created;


ALTER VIEW public.view_mischungxl_nodes_to_delete OWNER TO mt;

--
-- Name: view_mischungxl_nodes_to_backup; Type: VIEW; Schema: public; Owner: mt
--

CREATE VIEW public.view_mischungxl_nodes_to_backup AS
 SELECT nid
   FROM public.view_mischungxl_nodes
  WHERE ((status = 1) AND (NOT (nid IN ( SELECT view_mischungxl_nodes_to_delete.nid
           FROM public.view_mischungxl_nodes_to_delete))));


ALTER VIEW public.view_mischungxl_nodes_to_backup OWNER TO mt;

--
-- Name: vocabulary; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.vocabulary (
    vid integer NOT NULL,
    name character varying(255) DEFAULT ''::character varying NOT NULL,
    description text,
    help character varying(255) DEFAULT ''::character varying NOT NULL,
    relations public.smallint_unsigned DEFAULT 0 NOT NULL,
    hierarchy public.smallint_unsigned DEFAULT 0 NOT NULL,
    multiple public.smallint_unsigned DEFAULT 0 NOT NULL,
    required public.smallint_unsigned DEFAULT 0 NOT NULL,
    tags public.smallint_unsigned DEFAULT 0 NOT NULL,
    module character varying(255) DEFAULT ''::character varying NOT NULL,
    weight smallint DEFAULT 0 NOT NULL,
    language character varying(12) DEFAULT ''::character varying NOT NULL,
    CONSTRAINT vocabulary_vid_check CHECK ((vid >= 0))
);


ALTER TABLE public.vocabulary OWNER TO mt;

--
-- Name: vocabulary_node_types; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.vocabulary_node_types (
    vid public.int_unsigned DEFAULT 0 NOT NULL,
    type character varying(32) DEFAULT ''::character varying NOT NULL
);


ALTER TABLE public.vocabulary_node_types OWNER TO mt;

--
-- Name: vocabulary_vid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.vocabulary_vid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.vocabulary_vid_seq OWNER TO mt;

--
-- Name: vocabulary_vid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.vocabulary_vid_seq OWNED BY public.vocabulary.vid;


--
-- Name: watchdog; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.watchdog (
    wid integer NOT NULL,
    uid integer DEFAULT 0 NOT NULL,
    type character varying(16) DEFAULT ''::character varying NOT NULL,
    message text NOT NULL,
    variables text NOT NULL,
    severity public.smallint_unsigned DEFAULT 0 NOT NULL,
    link character varying(255) DEFAULT ''::character varying NOT NULL,
    location text NOT NULL,
    hostname character varying(128) DEFAULT ''::character varying NOT NULL,
    "timestamp" integer DEFAULT 0 NOT NULL,
    referer text
);


ALTER TABLE public.watchdog OWNER TO mt;

--
-- Name: watchdog_wid_seq; Type: SEQUENCE; Schema: public; Owner: mt
--

CREATE SEQUENCE public.watchdog_wid_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE public.watchdog_wid_seq OWNER TO mt;

--
-- Name: watchdog_wid_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: mt
--

ALTER SEQUENCE public.watchdog_wid_seq OWNED BY public.watchdog.wid;


--
-- Name: wysiwyg; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.wysiwyg (
    format integer DEFAULT 0 NOT NULL,
    editor character varying(128) DEFAULT ''::character varying NOT NULL,
    settings text
);


ALTER TABLE public.wysiwyg OWNER TO mt;

--
-- Name: wysiwyg_user; Type: TABLE; Schema: public; Owner: mt
--

CREATE TABLE public.wysiwyg_user (
    uid integer DEFAULT 0 NOT NULL,
    format integer,
    status smallint DEFAULT 0 NOT NULL,
    CONSTRAINT wysiwyg_user_status_check CHECK ((status >= 0)),
    CONSTRAINT wysiwyg_user_uid_check CHECK ((uid >= 0))
);


ALTER TABLE public.wysiwyg_user OWNER TO mt;

--
-- Name: access aid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.access ALTER COLUMN aid SET DEFAULT nextval('public.access_aid_seq'::regclass);


--
-- Name: actions_aid aid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.actions_aid ALTER COLUMN aid SET DEFAULT nextval('public.actions_aid_aid_seq'::regclass);


--
-- Name: aggregator_category cid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.aggregator_category ALTER COLUMN cid SET DEFAULT nextval('public.aggregator_category_cid_seq'::regclass);


--
-- Name: aggregator_feed fid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.aggregator_feed ALTER COLUMN fid SET DEFAULT nextval('public.aggregator_feed_fid_seq'::regclass);


--
-- Name: aggregator_item iid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.aggregator_item ALTER COLUMN iid SET DEFAULT nextval('public.aggregator_item_iid_seq'::regclass);


--
-- Name: authmap aid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.authmap ALTER COLUMN aid SET DEFAULT nextval('public.authmap_aid_seq'::regclass);


--
-- Name: batch bid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.batch ALTER COLUMN bid SET DEFAULT nextval('public.batch_bid_seq'::regclass);


--
-- Name: blocks bid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.blocks ALTER COLUMN bid SET DEFAULT nextval('public.blocks_bid_seq'::regclass);


--
-- Name: boxes bid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.boxes ALTER COLUMN bid SET DEFAULT nextval('public.boxes_bid_seq'::regclass);


--
-- Name: comments cid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.comments ALTER COLUMN cid SET DEFAULT nextval('public.comments_cid_seq'::regclass);


--
-- Name: devel_queries qid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.devel_queries ALTER COLUMN qid SET DEFAULT nextval('public.devel_queries_qid_seq'::regclass);


--
-- Name: devel_times tid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.devel_times ALTER COLUMN tid SET DEFAULT nextval('public.devel_times_tid_seq'::regclass);


--
-- Name: files fid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.files ALTER COLUMN fid SET DEFAULT nextval('public.files_fid_seq'::regclass);


--
-- Name: filter_formats format; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.filter_formats ALTER COLUMN format SET DEFAULT nextval('public.filter_formats_format_seq'::regclass);


--
-- Name: filters fid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.filters ALTER COLUMN fid SET DEFAULT nextval('public.filters_fid_seq'::regclass);


--
-- Name: flood fid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.flood ALTER COLUMN fid SET DEFAULT nextval('public.flood_fid_seq'::regclass);


--
-- Name: locales_source lid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.locales_source ALTER COLUMN lid SET DEFAULT nextval('public.locales_source_lid_seq'::regclass);


--
-- Name: menu_links mlid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.menu_links ALTER COLUMN mlid SET DEFAULT nextval('public.menu_links_mlid_seq'::regclass);


--
-- Name: mischungxl_artist_nodes djid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_artist_nodes ALTER COLUMN djid SET DEFAULT nextval('public.mischungxl_artist_nodes_djid_seq'::regclass);


--
-- Name: mischungxl_bookmarks id; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_bookmarks ALTER COLUMN id SET DEFAULT nextval('public.mischungxl_bookmarks_id_seq'::regclass);


--
-- Name: mischungxl_downloader_setpage id; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_downloader_setpage ALTER COLUMN id SET DEFAULT nextval('public.mischungxl_downloader_setpage_id_seq'::regclass);


--
-- Name: mischungxl_filter filterid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_filter ALTER COLUMN filterid SET DEFAULT nextval('public.mischungxl_filter_filterid_seq'::regclass);


--
-- Name: mischungxl_grabber_bestdjmix_bdm_mapping id; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_grabber_bestdjmix_bdm_mapping ALTER COLUMN id SET DEFAULT nextval('public.mischungxl_grabber_bestdjmix_bdm_mapping_id_seq'::regclass);


--
-- Name: mischungxl_listening id; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_listening ALTER COLUMN id SET DEFAULT nextval('public.mischungxl_listening_2_id_seq'::regclass);


--
-- Name: mischungxl_listening_log id; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_listening_log ALTER COLUMN id SET DEFAULT nextval('public.mischungxl_listening_id_seq'::regclass);


--
-- Name: mischungxl_user_settings id; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_user_settings ALTER COLUMN id SET DEFAULT nextval('public.mischungxl_user_settings_id_seq'::regclass);


--
-- Name: node nid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.node ALTER COLUMN nid SET DEFAULT nextval('public.node_nid_seq'::regclass);


--
-- Name: node_revisions vid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.node_revisions ALTER COLUMN vid SET DEFAULT nextval('public.node_revisions_vid_seq'::regclass);


--
-- Name: path_redirect rid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.path_redirect ALTER COLUMN rid SET DEFAULT nextval('public.path_redirect_rid_seq'::regclass);


--
-- Name: permission pid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.permission ALTER COLUMN pid SET DEFAULT nextval('public.permission_pid_seq'::regclass);


--
-- Name: role rid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.role ALTER COLUMN rid SET DEFAULT nextval('public.role_rid_seq'::regclass);


--
-- Name: services_endpoint eid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.services_endpoint ALTER COLUMN eid SET DEFAULT nextval('public.services_endpoint_eid_seq'::regclass);


--
-- Name: term_data tid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.term_data ALTER COLUMN tid SET DEFAULT nextval('public.term_data_tid_seq'::regclass);


--
-- Name: term_relation trid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.term_relation ALTER COLUMN trid SET DEFAULT nextval('public.term_relation_trid_seq'::regclass);


--
-- Name: term_synonym tsid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.term_synonym ALTER COLUMN tsid SET DEFAULT nextval('public.term_synonym_tsid_seq'::regclass);


--
-- Name: url_alias pid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.url_alias ALTER COLUMN pid SET DEFAULT nextval('public.url_alias_pid_seq'::regclass);


--
-- Name: users uid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.users ALTER COLUMN uid SET DEFAULT nextval('public.users_uid_seq'::regclass);


--
-- Name: vocabulary vid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.vocabulary ALTER COLUMN vid SET DEFAULT nextval('public.vocabulary_vid_seq'::regclass);


--
-- Name: watchdog wid; Type: DEFAULT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.watchdog ALTER COLUMN wid SET DEFAULT nextval('public.watchdog_wid_seq'::regclass);


--
-- Name: access access_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.access
    ADD CONSTRAINT access_pkey PRIMARY KEY (aid);


--
-- Name: actions_aid actions_aid_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.actions_aid
    ADD CONSTRAINT actions_aid_pkey PRIMARY KEY (aid);


--
-- Name: actions actions_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.actions
    ADD CONSTRAINT actions_pkey PRIMARY KEY (aid);


--
-- Name: aggregator_category_feed aggregator_category_feed_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.aggregator_category_feed
    ADD CONSTRAINT aggregator_category_feed_pkey PRIMARY KEY (cid, fid);


--
-- Name: aggregator_category_item aggregator_category_item_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.aggregator_category_item
    ADD CONSTRAINT aggregator_category_item_pkey PRIMARY KEY (cid, iid);


--
-- Name: aggregator_category aggregator_category_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.aggregator_category
    ADD CONSTRAINT aggregator_category_pkey PRIMARY KEY (cid);


--
-- Name: aggregator_category aggregator_category_title_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.aggregator_category
    ADD CONSTRAINT aggregator_category_title_key UNIQUE (title);


--
-- Name: aggregator_feed aggregator_feed_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.aggregator_feed
    ADD CONSTRAINT aggregator_feed_pkey PRIMARY KEY (fid);


--
-- Name: aggregator_feed aggregator_feed_title_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.aggregator_feed
    ADD CONSTRAINT aggregator_feed_title_key UNIQUE (title);


--
-- Name: aggregator_feed aggregator_feed_url_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.aggregator_feed
    ADD CONSTRAINT aggregator_feed_url_key UNIQUE (url);


--
-- Name: aggregator_item aggregator_item_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.aggregator_item
    ADD CONSTRAINT aggregator_item_pkey PRIMARY KEY (iid);


--
-- Name: authmap authmap_authname_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.authmap
    ADD CONSTRAINT authmap_authname_key UNIQUE (authname);


--
-- Name: authmap authmap_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.authmap
    ADD CONSTRAINT authmap_pkey PRIMARY KEY (aid);


--
-- Name: autoload_registry_file autoload_registry_file_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.autoload_registry_file
    ADD CONSTRAINT autoload_registry_file_pkey PRIMARY KEY (filename);


--
-- Name: autoload_registry autoload_registry_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.autoload_registry
    ADD CONSTRAINT autoload_registry_pkey PRIMARY KEY (name, type);


--
-- Name: batch batch_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.batch
    ADD CONSTRAINT batch_pkey PRIMARY KEY (bid);


--
-- Name: blocks blocks_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.blocks
    ADD CONSTRAINT blocks_pkey PRIMARY KEY (bid);


--
-- Name: blocks_roles blocks_roles_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.blocks_roles
    ADD CONSTRAINT blocks_roles_pkey PRIMARY KEY (module, delta, rid);


--
-- Name: blocks blocks_tmd_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.blocks
    ADD CONSTRAINT blocks_tmd_key UNIQUE (theme, module, delta);


--
-- Name: mischungxl_bookmarks bookmark; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_bookmarks
    ADD CONSTRAINT bookmark UNIQUE (nid, uid);


--
-- Name: boxes boxes_info_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.boxes
    ADD CONSTRAINT boxes_info_key UNIQUE (info);


--
-- Name: boxes boxes_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.boxes
    ADD CONSTRAINT boxes_pkey PRIMARY KEY (bid);


--
-- Name: cache_block cache_block_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.cache_block
    ADD CONSTRAINT cache_block_pkey PRIMARY KEY (cid);


--
-- Name: cache_filter cache_filter_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.cache_filter
    ADD CONSTRAINT cache_filter_pkey PRIMARY KEY (cid);


--
-- Name: cache_form cache_form_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.cache_form
    ADD CONSTRAINT cache_form_pkey PRIMARY KEY (cid);


--
-- Name: cache_menu cache_menu_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.cache_menu
    ADD CONSTRAINT cache_menu_pkey PRIMARY KEY (cid);


--
-- Name: cache_page cache_page_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.cache_page
    ADD CONSTRAINT cache_page_pkey PRIMARY KEY (cid);


--
-- Name: cache cache_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.cache
    ADD CONSTRAINT cache_pkey PRIMARY KEY (cid);


--
-- Name: cache_update cache_update_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.cache_update
    ADD CONSTRAINT cache_update_pkey PRIMARY KEY (cid);


--
-- Name: comments comments_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.comments
    ADD CONSTRAINT comments_pkey PRIMARY KEY (cid);


--
-- Name: ctools_css_cache ctools_css_cache_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.ctools_css_cache
    ADD CONSTRAINT ctools_css_cache_pkey PRIMARY KEY (cid);


--
-- Name: ctools_object_cache ctools_object_cache_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.ctools_object_cache
    ADD CONSTRAINT ctools_object_cache_pkey PRIMARY KEY (sid, obj, name);


--
-- Name: devel_queries devel_queries_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.devel_queries
    ADD CONSTRAINT devel_queries_pkey PRIMARY KEY (hash);


--
-- Name: devel_times devel_times_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.devel_times
    ADD CONSTRAINT devel_times_pkey PRIMARY KEY (tid);


--
-- Name: files files_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.files
    ADD CONSTRAINT files_pkey PRIMARY KEY (fid);


--
-- Name: filter_formats filter_formats_name_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.filter_formats
    ADD CONSTRAINT filter_formats_name_key UNIQUE (name);


--
-- Name: filter_formats filter_formats_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.filter_formats
    ADD CONSTRAINT filter_formats_pkey PRIMARY KEY (format);


--
-- Name: filters filters_fmd_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.filters
    ADD CONSTRAINT filters_fmd_key UNIQUE (format, module, delta);


--
-- Name: filters filters_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.filters
    ADD CONSTRAINT filters_pkey PRIMARY KEY (fid);


--
-- Name: flood flood_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.flood
    ADD CONSTRAINT flood_pkey PRIMARY KEY (fid);


--
-- Name: forum forum_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.forum
    ADD CONSTRAINT forum_pkey PRIMARY KEY (vid);


--
-- Name: history history_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.history
    ADD CONSTRAINT history_pkey PRIMARY KEY (uid, nid);


--
-- Name: imce_files imce_files_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.imce_files
    ADD CONSTRAINT imce_files_pkey PRIMARY KEY (fid);


--
-- Name: languages languages_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.languages
    ADD CONSTRAINT languages_pkey PRIMARY KEY (language);


--
-- Name: locales_source locales_source_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.locales_source
    ADD CONSTRAINT locales_source_pkey PRIMARY KEY (lid);


--
-- Name: locales_target locales_target_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.locales_target
    ADD CONSTRAINT locales_target_pkey PRIMARY KEY (language, lid, plural);


--
-- Name: menu_custom menu_custom_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.menu_custom
    ADD CONSTRAINT menu_custom_pkey PRIMARY KEY (menu_name);


--
-- Name: menu_links menu_links_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.menu_links
    ADD CONSTRAINT menu_links_pkey PRIMARY KEY (mlid);


--
-- Name: menu_router menu_router_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.menu_router
    ADD CONSTRAINT menu_router_pkey PRIMARY KEY (path);


--
-- Name: mischungxl_artist_nodes mischungxl_artist_nodes_djid_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_artist_nodes
    ADD CONSTRAINT mischungxl_artist_nodes_djid_key UNIQUE (djid);


--
-- Name: mischungxl_artist_nodes mischungxl_artist_nodes_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_artist_nodes
    ADD CONSTRAINT mischungxl_artist_nodes_pkey PRIMARY KEY (nid);


--
-- Name: mischungxl_bookmarks mischungxl_bookmarks_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_bookmarks
    ADD CONSTRAINT mischungxl_bookmarks_pkey PRIMARY KEY (id);


--
-- Name: mischungxl_downloader_setpage mischungxl_downloader_setpage_id_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_downloader_setpage
    ADD CONSTRAINT mischungxl_downloader_setpage_id_key UNIQUE (id);


--
-- Name: mischungxl_filter mischungxl_filter_filterid_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_filter
    ADD CONSTRAINT mischungxl_filter_filterid_key UNIQUE (filterid);


--
-- Name: mischungxl_grabber_bestdjmix_bdm_mapping mischungxl_grabber_bestdjmix_bdm_mapping_bdmid_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_grabber_bestdjmix_bdm_mapping
    ADD CONSTRAINT mischungxl_grabber_bestdjmix_bdm_mapping_bdmid_key UNIQUE (bdmid);


--
-- Name: mischungxl_grabber_bestdjmix_bdm_mapping mischungxl_grabber_bestdjmix_bdm_mapping_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_grabber_bestdjmix_bdm_mapping
    ADD CONSTRAINT mischungxl_grabber_bestdjmix_bdm_mapping_pkey PRIMARY KEY (id);


--
-- Name: mischungxl_listening_log mischungxl_listening_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_listening_log
    ADD CONSTRAINT mischungxl_listening_pkey PRIMARY KEY (id);


--
-- Name: mischungxl_nodes mischungxl_nodes_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_nodes
    ADD CONSTRAINT mischungxl_nodes_pkey PRIMARY KEY (nid);


--
-- Name: node_access node_access_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.node_access
    ADD CONSTRAINT node_access_pkey PRIMARY KEY (nid, gid, realm);


--
-- Name: node_comment_statistics node_comment_statistics_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.node_comment_statistics
    ADD CONSTRAINT node_comment_statistics_pkey PRIMARY KEY (nid);


--
-- Name: node_counter node_counter_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.node_counter
    ADD CONSTRAINT node_counter_pkey PRIMARY KEY (nid);


--
-- Name: node node_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.node
    ADD CONSTRAINT node_pkey PRIMARY KEY (nid);


--
-- Name: node_revisions node_revisions_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.node_revisions
    ADD CONSTRAINT node_revisions_pkey PRIMARY KEY (vid);


--
-- Name: node_type node_type_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.node_type
    ADD CONSTRAINT node_type_pkey PRIMARY KEY (type);


--
-- Name: node node_vid_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.node
    ADD CONSTRAINT node_vid_key UNIQUE (vid);


--
-- Name: nodevote nodevote_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.nodevote
    ADD CONSTRAINT nodevote_pkey PRIMARY KEY (uid, nid);


--
-- Name: path_redirect path_redirect_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.path_redirect
    ADD CONSTRAINT path_redirect_pkey PRIMARY KEY (rid);


--
-- Name: path_redirect path_redirect_source_language_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.path_redirect
    ADD CONSTRAINT path_redirect_source_language_key UNIQUE (source, language);


--
-- Name: permission permission_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.permission
    ADD CONSTRAINT permission_pkey PRIMARY KEY (pid);


--
-- Name: role role_name_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.role
    ADD CONSTRAINT role_name_key UNIQUE (name);


--
-- Name: role role_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.role
    ADD CONSTRAINT role_pkey PRIMARY KEY (rid);


--
-- Name: semaphore semaphore_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.semaphore
    ADD CONSTRAINT semaphore_pkey PRIMARY KEY (name);


--
-- Name: services_endpoint services_endpoint_name_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.services_endpoint
    ADD CONSTRAINT services_endpoint_name_key UNIQUE (name);


--
-- Name: services_endpoint services_endpoint_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.services_endpoint
    ADD CONSTRAINT services_endpoint_pkey PRIMARY KEY (eid);


--
-- Name: sessions sessions_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.sessions
    ADD CONSTRAINT sessions_pkey PRIMARY KEY (sid);


--
-- Name: sys_dbpatchlevel sys_dbpatchlevel_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.sys_dbpatchlevel
    ADD CONSTRAINT sys_dbpatchlevel_pkey PRIMARY KEY (pname);


--
-- Name: system system_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.system
    ADD CONSTRAINT system_pkey PRIMARY KEY (filename);


--
-- Name: term_data term_data_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.term_data
    ADD CONSTRAINT term_data_pkey PRIMARY KEY (tid);


--
-- Name: term_hierarchy term_hierarchy_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.term_hierarchy
    ADD CONSTRAINT term_hierarchy_pkey PRIMARY KEY (tid, parent);


--
-- Name: term_node term_node_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.term_node
    ADD CONSTRAINT term_node_pkey PRIMARY KEY (tid, vid);


--
-- Name: term_relation term_relation_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.term_relation
    ADD CONSTRAINT term_relation_pkey PRIMARY KEY (trid);


--
-- Name: term_relation term_relation_tid1_tid2_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.term_relation
    ADD CONSTRAINT term_relation_tid1_tid2_key UNIQUE (tid1, tid2);


--
-- Name: term_synonym term_synonym_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.term_synonym
    ADD CONSTRAINT term_synonym_pkey PRIMARY KEY (tsid);


--
-- Name: tokenauth_tokens tokenauth_tokens_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.tokenauth_tokens
    ADD CONSTRAINT tokenauth_tokens_pkey PRIMARY KEY (token);


--
-- Name: tokenauth_tokens tokenauth_tokens_uid_key_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.tokenauth_tokens
    ADD CONSTRAINT tokenauth_tokens_uid_key_key UNIQUE (uid);


--
-- Name: url_alias url_alias_dst_language_pid_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.url_alias
    ADD CONSTRAINT url_alias_dst_language_pid_key UNIQUE (dst, language, pid);


--
-- Name: url_alias url_alias_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.url_alias
    ADD CONSTRAINT url_alias_pkey PRIMARY KEY (pid);


--
-- Name: users users_name_key; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_name_key UNIQUE (name);


--
-- Name: users users_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_pkey PRIMARY KEY (uid);


--
-- Name: users_roles users_roles_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.users_roles
    ADD CONSTRAINT users_roles_pkey PRIMARY KEY (uid, rid);


--
-- Name: variable variable_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.variable
    ADD CONSTRAINT variable_pkey PRIMARY KEY (name);


--
-- Name: vocabulary_node_types vocabulary_node_types_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.vocabulary_node_types
    ADD CONSTRAINT vocabulary_node_types_pkey PRIMARY KEY (type, vid);


--
-- Name: vocabulary vocabulary_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.vocabulary
    ADD CONSTRAINT vocabulary_pkey PRIMARY KEY (vid);


--
-- Name: watchdog watchdog_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.watchdog
    ADD CONSTRAINT watchdog_pkey PRIMARY KEY (wid);


--
-- Name: wysiwyg wysiwyg_pkey; Type: CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.wysiwyg
    ADD CONSTRAINT wysiwyg_pkey PRIMARY KEY (format);


--
-- Name: aggregator_category_feed_fid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX aggregator_category_feed_fid_idx ON public.aggregator_category_feed USING btree (fid);


--
-- Name: aggregator_category_item_iid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX aggregator_category_item_iid_idx ON public.aggregator_category_item USING btree (iid);


--
-- Name: aggregator_item_fid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX aggregator_item_fid_idx ON public.aggregator_item USING btree (fid);


--
-- Name: autoload_registry_hook_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX autoload_registry_hook_idx ON public.autoload_registry USING btree (type, weight, module);


--
-- Name: batch_token_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX batch_token_idx ON public.batch USING btree (token);


--
-- Name: blocks_list_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX blocks_list_idx ON public.blocks USING btree (theme, status, region, weight, module);


--
-- Name: blocks_roles_rid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX blocks_roles_rid_idx ON public.blocks_roles USING btree (rid);


--
-- Name: cache_block_expire_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX cache_block_expire_idx ON public.cache_block USING btree (expire);


--
-- Name: cache_expire_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX cache_expire_idx ON public.cache USING btree (expire);


--
-- Name: cache_filter_expire_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX cache_filter_expire_idx ON public.cache_filter USING btree (expire);


--
-- Name: cache_form_expire_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX cache_form_expire_idx ON public.cache_form USING btree (expire);


--
-- Name: cache_menu_expire_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX cache_menu_expire_idx ON public.cache_menu USING btree (expire);


--
-- Name: cache_page_expire_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX cache_page_expire_idx ON public.cache_page USING btree (expire);


--
-- Name: cache_update_expire_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX cache_update_expire_idx ON public.cache_update USING btree (expire);


--
-- Name: comments_comment_uid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX comments_comment_uid_idx ON public.comments USING btree (uid);


--
-- Name: comments_nid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX comments_nid_idx ON public.comments USING btree (nid);


--
-- Name: comments_pid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX comments_pid_idx ON public.comments USING btree (pid);


--
-- Name: comments_status_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX comments_status_idx ON public.comments USING btree (status);


--
-- Name: ctools_object_cache_updated_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX ctools_object_cache_updated_idx ON public.ctools_object_cache USING btree (updated);


--
-- Name: devel_queries_qid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX devel_queries_qid_idx ON public.devel_queries USING btree (qid);


--
-- Name: devel_times_qid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX devel_times_qid_idx ON public.devel_times USING btree (qid);


--
-- Name: files_status_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX files_status_idx ON public.files USING btree (status);


--
-- Name: files_timestamp_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX files_timestamp_idx ON public.files USING btree ("timestamp");


--
-- Name: files_uid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX files_uid_idx ON public.files USING btree (uid);


--
-- Name: filters_list_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX filters_list_idx ON public.filters USING btree (format, weight, module, delta);


--
-- Name: flood_allow_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX flood_allow_idx ON public.flood USING btree (event, hostname, "timestamp");


--
-- Name: forum_nid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX forum_nid_idx ON public.forum USING btree (nid);


--
-- Name: forum_tid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX forum_tid_idx ON public.forum USING btree (tid);


--
-- Name: history_nid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX history_nid_idx ON public.history USING btree (nid);


--
-- Name: index_listening_uid; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX index_listening_uid ON public.mischungxl_listening_log USING btree (uid);


--
-- Name: languages_list_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX languages_list_idx ON public.languages USING btree (weight, name);


--
-- Name: listening_log_nid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX listening_log_nid_idx ON public.mischungxl_listening USING btree (nid);


--
-- Name: listening_log_timestamp_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX listening_log_timestamp_idx ON public.mischungxl_listening_log USING btree ("timestamp");


--
-- Name: listening_log_uid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX listening_log_uid_idx ON public.mischungxl_listening USING btree (uid);


--
-- Name: listening_timestamp_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX listening_timestamp_idx ON public.mischungxl_listening USING btree ("timestamp");


--
-- Name: locales_source_source_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX locales_source_source_idx ON public.locales_source USING btree (substr(source, 1, 30));


--
-- Name: locales_target_lid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX locales_target_lid_idx ON public.locales_target USING btree (lid);


--
-- Name: locales_target_plid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX locales_target_plid_idx ON public.locales_target USING btree (plid);


--
-- Name: locales_target_plural_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX locales_target_plural_idx ON public.locales_target USING btree (plural);


--
-- Name: menu_links_menu_parents_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX menu_links_menu_parents_idx ON public.menu_links USING btree (menu_name, p1, p2, p3, p4, p5, p6, p7, p8, p9);


--
-- Name: menu_links_menu_plid_expand_child_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX menu_links_menu_plid_expand_child_idx ON public.menu_links USING btree (menu_name, plid, expanded, has_children);


--
-- Name: menu_links_path_menu_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX menu_links_path_menu_idx ON public.menu_links USING btree (substr((link_path)::text, 1, 128), menu_name);


--
-- Name: menu_links_router_path_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX menu_links_router_path_idx ON public.menu_links USING btree (substr((router_path)::text, 1, 128));


--
-- Name: menu_router_fit_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX menu_router_fit_idx ON public.menu_router USING btree (fit);


--
-- Name: menu_router_tab_parent_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX menu_router_tab_parent_idx ON public.menu_router USING btree (tab_parent);


--
-- Name: menu_router_tab_root_weight_title_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX menu_router_tab_root_weight_title_idx ON public.menu_router USING btree (substr((tab_root)::text, 1, 64), weight, title);


--
-- Name: mischungxl_artist_nodes_lastfm_artistinfo_timestamp_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX mischungxl_artist_nodes_lastfm_artistinfo_timestamp_idx ON public.mischungxl_artist_nodes USING btree (lastfm_artistinfo_timestamp);


--
-- Name: mischungxl_artist_nodes_nid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX mischungxl_artist_nodes_nid_idx ON public.mischungxl_artist_nodes USING btree (nid);


--
-- Name: mischungxl_listening_nid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX mischungxl_listening_nid_idx ON public.mischungxl_listening_log USING btree (nid);


--
-- Name: mischungxl_nodes_tracks_nid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX mischungxl_nodes_tracks_nid_idx ON public.mischungxl_nodes_tracks USING btree (nid);


--
-- Name: mischungxl_scores_uid_nid_key; Type: INDEX; Schema: public; Owner: mt
--

CREATE UNIQUE INDEX mischungxl_scores_uid_nid_key ON public.mischungxl_scores USING btree (nid, uid);


--
-- Name: mischungxl_term_artist_artist_djid_src_key; Type: INDEX; Schema: public; Owner: mt
--

CREATE UNIQUE INDEX mischungxl_term_artist_artist_djid_src_key ON public.mischungxl_term_artist_artist USING btree (nid_src, nid_dst);


--
-- Name: node_comment_statistics_comment_count_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX node_comment_statistics_comment_count_idx ON public.node_comment_statistics USING btree (comment_count);


--
-- Name: node_comment_statistics_last_comment_uid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX node_comment_statistics_last_comment_uid_idx ON public.node_comment_statistics USING btree (last_comment_uid);


--
-- Name: node_comment_statistics_node_comment_timestamp_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX node_comment_statistics_node_comment_timestamp_idx ON public.node_comment_statistics USING btree (last_comment_timestamp);


--
-- Name: node_node_changed_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX node_node_changed_idx ON public.node USING btree (changed);


--
-- Name: node_node_created_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX node_node_created_idx ON public.node USING btree (created);


--
-- Name: node_node_moderate_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX node_node_moderate_idx ON public.node USING btree (moderate);


--
-- Name: node_node_promote_status_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX node_node_promote_status_idx ON public.node USING btree (promote, status);


--
-- Name: node_node_status_type_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX node_node_status_type_idx ON public.node USING btree (status, type, nid);


--
-- Name: node_node_title_type_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX node_node_title_type_idx ON public.node USING btree (title, substr((type)::text, 1, 4));


--
-- Name: node_node_type_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX node_node_type_idx ON public.node USING btree (substr((type)::text, 1, 4));


--
-- Name: node_revisions_nid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX node_revisions_nid_idx ON public.node_revisions USING btree (nid);


--
-- Name: node_revisions_uid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX node_revisions_uid_idx ON public.node_revisions USING btree (uid);


--
-- Name: node_tnid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX node_tnid_idx ON public.node USING btree (tnid);


--
-- Name: node_translate_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX node_translate_idx ON public.node USING btree (translate);


--
-- Name: node_uid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX node_uid_idx ON public.node USING btree (uid);


--
-- Name: nodevote_node_nid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX nodevote_node_nid_idx ON public.nodevote USING btree (nid);


--
-- Name: nodevote_timestamp_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX nodevote_timestamp_idx ON public.nodevote USING btree ("timestamp" DESC);


--
-- Name: nodevote_user_id_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX nodevote_user_id_idx ON public.nodevote USING btree (uid);


--
-- Name: permission_rid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX permission_rid_idx ON public.permission USING btree (rid);


--
-- Name: semaphore_expire_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX semaphore_expire_idx ON public.semaphore USING btree (expire);


--
-- Name: sessions_timestamp_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX sessions_timestamp_idx ON public.sessions USING btree ("timestamp");


--
-- Name: sessions_uid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX sessions_uid_idx ON public.sessions USING btree (uid);


--
-- Name: system_bootstrap_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX system_bootstrap_idx ON public.system USING btree (substr((type)::text, 1, 12), status, bootstrap, weight, filename);


--
-- Name: system_modules_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX system_modules_idx ON public.system USING btree (substr((type)::text, 1, 12), status, weight, filename);


--
-- Name: system_type_name_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX system_type_name_idx ON public.system USING btree (substr((type)::text, 1, 12), name);


--
-- Name: term_data_taxonomy_tree_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX term_data_taxonomy_tree_idx ON public.term_data USING btree (vid, weight, name);


--
-- Name: term_data_vid_name_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX term_data_vid_name_idx ON public.term_data USING btree (vid, name);


--
-- Name: term_hierarchy_parent_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX term_hierarchy_parent_idx ON public.term_hierarchy USING btree (parent);


--
-- Name: term_node_nid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX term_node_nid_idx ON public.term_node USING btree (nid);


--
-- Name: term_node_vid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX term_node_vid_idx ON public.term_node USING btree (vid);


--
-- Name: term_relation_tid2_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX term_relation_tid2_idx ON public.term_relation USING btree (tid2);


--
-- Name: term_synonym_name_tid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX term_synonym_name_tid_idx ON public.term_synonym USING btree (name, tid);


--
-- Name: term_synonym_tid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX term_synonym_tid_idx ON public.term_synonym USING btree (tid);


--
-- Name: url_alias_src_language_pid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX url_alias_src_language_pid_idx ON public.url_alias USING btree (src, language, pid);


--
-- Name: users_access_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX users_access_idx ON public.users USING btree (access);


--
-- Name: users_created_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX users_created_idx ON public.users USING btree (created);


--
-- Name: users_mail_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX users_mail_idx ON public.users USING btree (mail);


--
-- Name: users_roles_rid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX users_roles_rid_idx ON public.users_roles USING btree (rid);


--
-- Name: vocabulary_list_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX vocabulary_list_idx ON public.vocabulary USING btree (weight, name);


--
-- Name: vocabulary_node_types_vid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX vocabulary_node_types_vid_idx ON public.vocabulary_node_types USING btree (vid);


--
-- Name: watchdog_type_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX watchdog_type_idx ON public.watchdog USING btree (type);


--
-- Name: wysiwyg_user_format_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX wysiwyg_user_format_idx ON public.wysiwyg_user USING btree (format);


--
-- Name: wysiwyg_user_uid_idx; Type: INDEX; Schema: public; Owner: mt
--

CREATE INDEX wysiwyg_user_uid_idx ON public.wysiwyg_user USING btree (uid);


--
-- Name: mischungxl_bookmarks mischungxl_bookmarks_nid_fkey; Type: FK CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_bookmarks
    ADD CONSTRAINT mischungxl_bookmarks_nid_fkey FOREIGN KEY (nid) REFERENCES public.mischungxl_nodes(nid);


--
-- Name: mischungxl_listening mischungxl_listening_2_nid_fkey; Type: FK CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_listening
    ADD CONSTRAINT mischungxl_listening_2_nid_fkey FOREIGN KEY (nid) REFERENCES public.mischungxl_nodes(nid);


--
-- Name: mischungxl_listening_log mischungxl_listening_nid_fkey; Type: FK CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_listening_log
    ADD CONSTRAINT mischungxl_listening_nid_fkey FOREIGN KEY (nid) REFERENCES public.mischungxl_nodes(nid);


--
-- Name: mischungxl_nodes_tracks mischungxl_nodes_tracks_nid_fkey; Type: FK CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_nodes_tracks
    ADD CONSTRAINT mischungxl_nodes_tracks_nid_fkey FOREIGN KEY (nid) REFERENCES public.mischungxl_nodes(nid);


--
-- Name: mischungxl_scores mischungxl_scores_nid_fkey; Type: FK CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_scores
    ADD CONSTRAINT mischungxl_scores_nid_fkey FOREIGN KEY (nid) REFERENCES public.node(nid);


--
-- Name: mischungxl_term_artist_artist mischungxl_term_artist_artist_nid_dst_fkey; Type: FK CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_term_artist_artist
    ADD CONSTRAINT mischungxl_term_artist_artist_nid_dst_fkey FOREIGN KEY (nid_dst) REFERENCES public.mischungxl_artist_nodes(nid);


--
-- Name: mischungxl_term_artist_artist mischungxl_term_artist_artist_nid_src_fkey; Type: FK CONSTRAINT; Schema: public; Owner: mt
--

ALTER TABLE ONLY public.mischungxl_term_artist_artist
    ADD CONSTRAINT mischungxl_term_artist_artist_nid_src_fkey FOREIGN KEY (nid_src) REFERENCES public.mischungxl_artist_nodes(nid);


--
-- PostgreSQL database dump complete
--

