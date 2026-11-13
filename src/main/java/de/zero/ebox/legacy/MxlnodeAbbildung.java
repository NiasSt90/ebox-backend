package de.zero.ebox.legacy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import de.zero.ebox.set.SetLeser;
import de.zero.ebox.set.SetLesedaten;
import de.zero.ebox.set.SetLesedaten.ArtistKurz;
import de.zero.ebox.set.SetLesedaten.Begriff;
import de.zero.ebox.set.SetLesedaten.Kommentar;
import de.zero.ebox.set.SetLesedaten.KommentarSicht;
import de.zero.ebox.set.SetLesedaten.SetDaten;
import de.zero.ebox.set.SetLesedaten.Track;
import de.zero.ebox.set.SetLesedaten.Vote;
import de.zero.ebox.user.AktuellerNutzer;
import de.zero.ebox.user.DrupalProperties;
import de.zero.ebox.user.DrupalRechte;

/**
 * Baut das Objekt {@code Mxlnode} der Legacy-API (Vertrag, „Das Objekt Mxlnode“;
 * {@code restapi/mxlnode.php}) aus {@link SetLesedaten}. Die Schlüsselreihenfolge folgt der
 * PHP-Klasse, {@code dj} steht zuletzt und fehlt ganz, wenn das Set keine Artists hat.
 */
@Component
class MxlnodeAbbildung {

	/** Seitengröße des Services-Kommentar-Index ({@code services_comment_index_page_size}, nicht gesetzt). */
	private static final int KOMMENTARE_STANDARD = 20;

	/** Von {@code mischungxl_load} angefragte Seitengröße; gilt nur mit „perform unlimited index queries“. */
	private static final int KOMMENTARE_UNBEGRENZT = 1000;

	private final SetLeser setLeser;

	private final DrupalRechte rechte;

	private final String baseUrl;

	MxlnodeAbbildung(SetLeser setLeser, DrupalRechte rechte, DrupalProperties drupal) {
		this.setLeser = setLeser;
		this.rechte = rechte;
		this.baseUrl = drupal.baseUrl();
	}

	/** Lädt die Nodes aus Sicht des Nutzers; Ergebnis nach nid, unbekannte fehlen. */
	Map<Integer, SetLesedaten> lade(Collection<Integer> nids, AktuellerNutzer nutzer) {
		KommentarSicht sicht = new KommentarSicht(rechte.hat(nutzer.uid(), "administer comments"),
				rechte.hat(nutzer.uid(), "perform unlimited index queries") ? KOMMENTARE_UNBEGRENZT : KOMMENTARE_STANDARD);
		return setLeser.lade(nids, nutzer.uid(), sicht, System.currentTimeMillis() / 1000);
	}

	/** {@code new Mxlnode(false)}: alle Felder leer, so antwortet Drupal auf eine unbekannte nid. */
	Map<String, @Nullable Object> leer() {
		Map<String, @Nullable Object> m = kopf(null, null, null, null, null, null, null, null);
		m.put("setcreated", null);
		m.put("lastheard", null);
		m.put("duration", null);
		m.put("taxonomy", null);
		m.put("votes", null);
		m.put("bookmarked", null);
		m.put("trackinfo", List.of());
		m.put("comments", null);
		m.put("artists", List.of());
		m.put("myplaycount", null);
		m.put("allplaycount", null);
		m.put("djset", null);
		return m;
	}

	Map<String, @Nullable Object> abbilden(SetLesedaten node) {
		SetDaten set = node.set();
		if (set == null) {
			// andere Node-Typen: mischungxl_load läuft nicht, nur Node-Felder und Begriffe
			Map<String, @Nullable Object> m = kopf(node.nid(), node.uid(), node.eigentuemerName(), null, null, node.status(),
					node.erstellt(), node.geaendert());
			m.put("setcreated", null);
			m.put("lastheard", null);
			m.put("duration", null);
			m.put("taxonomy", taxonomie(node.begriffe()));
			m.put("votes", null);
			m.put("bookmarked", null);
			m.put("trackinfo", List.of());
			m.put("comments", null);
			m.put("artists", List.of());
			m.put("myplaycount", null);
			m.put("allplaycount", null);
			m.put("djset", null);
			return m;
		}
		Map<String, @Nullable Object> m = kopf(node.nid(), node.uid(), node.eigentuemerName(), set.anzeigetitel(),
				set.replacetitle(), node.status(), node.erstellt(), node.geaendert());
		Integer setErstellt = set.setErstellt();
		m.put("setcreated", setErstellt == null || setErstellt < 10000 ? null : setErstellt);
		m.put("lastheard", set.zuletztGehoert());
		m.put("duration", set.dauer());
		m.put("taxonomy", taxonomie(node.begriffe()));
		m.put("votes", votes(set));
		m.put("bookmarked", set.gemerkt());
		m.put("trackinfo", set.tracks().stream().map(MxlnodeAbbildung::track).toList());
		m.put("comments", set.kommentare().stream().map(this::kommentar).toList());
		List<Map<String, @Nullable Object>> artists = new ArrayList<>();
		for (ArtistKurz artist : set.artists()) {
			Map<String, @Nullable Object> a = new LinkedHashMap<>();
			a.put("djid", artist.djid());
			a.put("artistnid", artist.vorhanden() ? artist.nid() : null);
			artists.add(a);
		}
		m.put("artists", artists);
		m.put("myplaycount", set.playsEigene());
		m.put("allplaycount", set.playsGesamt());
		m.put("djset", null);
		if (!set.artists().isEmpty()) {
			ArtistKurz erster = set.artists().getFirst();
			Map<String, @Nullable Object> dj = new LinkedHashMap<>();
			dj.put("id", erster.djid());
			dj.put("name", erster.titel());
			dj.put("country", erster.land());
			dj.put("lastfm_artistinfo_timestamp", erster.lastfmZeitstempel());
			m.put("dj", dj);
		}
		return m;
	}

	private static Map<String, @Nullable Object> kopf(@Nullable Integer nid, @Nullable Integer uid, @Nullable String name,
			@Nullable String title, @Nullable String replacetitle, @Nullable Integer status, @Nullable Long created,
			@Nullable Long changed) {
		Map<String, @Nullable Object> m = new LinkedHashMap<>();
		m.put("nid", nid);
		m.put("uid", uid);
		m.put("name", name);
		m.put("title", title);
		m.put("replacetitle", replacetitle);
		m.put("status", status);
		m.put("created", created);
		m.put("changed", changed);
		return m;
	}

	/** PHP-Array mit tid als Schlüssel: als Objekt, leer als {@code []}. */
	private static Object taxonomie(List<Begriff> begriffe) {
		if (begriffe.isEmpty()) {
			return List.of();
		}
		Map<String, Object> m = new LinkedHashMap<>();
		for (Begriff b : begriffe) {
			Map<String, @Nullable Object> t = new LinkedHashMap<>();
			t.put("tid", b.tid());
			t.put("vid", b.vid());
			t.put("name", b.name());
			t.put("description", b.beschreibung());
			t.put("weight", b.gewicht());
			t.put("v_weight_unused", b.vokabularGewicht());
			m.put(Integer.toString(b.tid()), t);
		}
		return m;
	}

	private static Map<String, @Nullable Object> votes(SetDaten set) {
		Map<String, @Nullable Object> v = new LinkedHashMap<>();
		v.put("my", set.meinVote());
		BigDecimal schnitt = set.voteSchnitt();
		// round($avg, 1); ein Schnitt von 0 gilt in Drupal als „keine Votes“
		v.put("avg", schnitt == null || schnitt.signum() == 0 ? null : schnitt.setScale(1, RoundingMode.HALF_UP).doubleValue());
		v.put("count", set.voteAnzahl());
		Vote ersterGuter = null;
		for (Vote vote : set.votes()) {
			if (vote.vote() >= 4 && (ersterGuter == null || vote.zeitstempel() < ersterGuter.zeitstempel())) {
				ersterGuter = vote;
			}
		}
		v.put("firstgoodvote", ersterGuter == null ? null : voteFelder(ersterGuter));
		List<Map<String, @Nullable String>> alle = new ArrayList<>();
		int summe = 0;
		for (Vote vote : set.votes()) {
			Map<String, @Nullable String> felder = voteFelder(vote);
			alle.add(felder);
			int vergleich = phpVergleicheMit3(felder.get("vote"));
			if (vergleich > 0) {
				summe++;
			}
			if (vergleich < 0) {
				summe--;
			}
		}
		v.put("all", alle);
		v.put("sum", summe);
		return v;
	}

	/**
	 * Drupal setzt {@code uid,name,vote,timestamp} per {@code ||} zusammen und zerlegt wieder an Kommas –
	 * ein Komma im Nutzernamen verschiebt die Felder. Nachgebaut, weil Clients die Felder lesen.
	 */
	private static Map<String, @Nullable String> voteFelder(Vote vote) {
		String[] teile = (vote.uid() + "," + vote.name() + "," + vote.vote() + "," + vote.zeitstempel()).split(",", -1);
		Map<String, @Nullable String> m = new LinkedHashMap<>();
		m.put("uid", teile[0]);
		m.put("name", teile.length > 1 ? teile[1] : null);
		m.put("vote", teile.length > 2 ? teile[2] : null);
		m.put("timestamp", teile.length > 3 ? teile[3] : null);
		return m;
	}

	/** PHP-8-Vergleich {@code $vote <=> 3}: numerisch, sonst als String. */
	private static int phpVergleicheMit3(@Nullable String wert) {
		if (wert == null) {
			return -1;
		}
		try {
			return Double.compare(Double.parseDouble(wert.strip()), 3);
		}
		catch (NumberFormatException e) {
			return Integer.signum(wert.compareTo("3"));
		}
	}

	private static Map<String, @Nullable Object> track(Track t) {
		Map<String, @Nullable Object> m = new LinkedHashMap<>();
		String pfad = t.pfadRelativ() == null ? "" : t.pfadRelativ();
		m.put("filename", pfad.substring(pfad.lastIndexOf('/') + 1));
		m.put("downloadfilename", t.downloadname());
		m.put("fsize", t.groesse());
		m.put("duration", t.dauer());
		m.put("frequency", t.frequenz());
		m.put("bitrate", t.bitrate());
		m.put("mode", t.modus());
		// implode(',', explode(',', $artists)) ergibt den gespeicherten Text; NULL wird zu ""
		m.put("artist", t.artists() == null ? "" : t.artists());
		m.put("title", t.titel());
		return m;
	}

	/** Alle Spalten von {@code comments} außer {@code hostname} und {@code mail} (Datenleck), plus {@code uri}. */
	private Map<String, @Nullable Object> kommentar(Kommentar k) {
		Map<String, @Nullable Object> m = new LinkedHashMap<>();
		m.put("cid", k.cid());
		m.put("pid", k.pid());
		m.put("nid", k.nid());
		m.put("uid", k.uid());
		m.put("subject", k.betreff());
		m.put("comment", k.text());
		m.put("timestamp", k.zeitstempel());
		m.put("status", k.status());
		m.put("format", k.format());
		m.put("thread", k.thread());
		m.put("name", k.name());
		m.put("homepage", k.homepage());
		m.put("uri", baseUrl + "/js-api/comments/" + k.cid());
		return m;
	}
}
