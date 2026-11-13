package de.zero.ebox.set;

import static de.zero.ebox.db.legacy.Tables.COMMENTS;
import static de.zero.ebox.db.legacy.Tables.NODEVOTE;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import de.zero.ebox.SeededLegacyDatabaseTestConfiguration;
import de.zero.ebox.set.SetLesedaten.ArtistKurz;
import de.zero.ebox.set.SetLesedaten.Begriff;
import de.zero.ebox.set.SetLesedaten.KommentarSicht;
import de.zero.ebox.set.SetLesedaten.SetDaten;
import de.zero.ebox.set.SetLesedaten.Track;
import de.zero.ebox.set.SetLesedaten.Vote;

/** Lesemodell gegen den Seed (Übersicht im Kopf von {@code seed.sql}). */
@SpringBootTest
@Import(SeededLegacyDatabaseTestConfiguration.class)
class SetLeserIntegrationTest {

	/** Nach allen Seed-Plays (letzter: 1792080000) plus Mindestpause. */
	private static final long SPAETER = 1_792_600_000L;

	private static final KommentarSicht NUTZER_SICHT = new KommentarSicht(false, 20);

	@Autowired
	SetLeser leser;

	@Autowired
	DSLContext dsl;

	@Test
	void setAusSichtDesNutzers() {
		SetDaten set = set(2001, 2, SPAETER);
		assertThat(set.anzeigetitel()).isEqualTo("nova kestrel - deep session 041");
		assertThat(set.artists()).extracting(ArtistKurz::nid, ArtistKurz::djid, ArtistKurz::titel).containsExactly(
				org.assertj.core.groups.Tuple.tuple(1001, 1, "nova kestrel"));
		assertThat(set.gemerkt()).isFalse();
		assertThat(set.zuletztGehoert()).isEqualTo(1791524700);
		assertThat(set.playsGesamt()).isEqualTo(2);
		assertThat(set.playsEigene()).isEqualTo(2);
		assertThat(set.votes()).extracting(Vote::uid).containsExactlyInAnyOrder(2, 4);
		assertThat(set.meinVote()).isEqualTo(5);
		assertThat(set.voteSchnitt()).isEqualByComparingTo("5");
		assertThat(set.voteAnzahl()).isEqualTo(2);
		assertThat(set.kommentare()).extracting(SetLesedaten.Kommentar::cid).containsExactly(1);
	}

	@Test
	void playsZaehlenErstNachDerMindestpause() {
		long kurzNachZweitemPlay = 1791524700L + 600;
		SetDaten set = set(2001, 2, kurzNachZweitemPlay);
		assertThat(set.playsGesamt()).isEqualTo(1);
		assertThat(set.playsEigene()).isEqualTo(1);
		assertThat(set(2001, 3, SPAETER).playsEigene()).isZero();
	}

	@Test
	void bookmarkUndEigenerVoteHaengenAmNutzer() {
		assertThat(set(2003, 2, SPAETER).gemerkt()).isTrue();
		assertThat(set(2003, 0, SPAETER).gemerkt()).isFalse();
		assertThat(set(2003, 0, SPAETER).meinVote()).isNull();
		assertThat(set(2003, 0, SPAETER).zuletztGehoert()).isNull();
	}

	@Test
	void anzeigetitelMitMehrerenArtistsUndOhneArtist() {
		SetDaten b2b = set(2004, 0, SPAETER);
		assertThat(b2b.artists()).extracting(ArtistKurz::nid).containsExactly(1001, 1004);
		assertThat(b2b.anzeigetitel()).isEqualTo("ilka sommer b2b nova kestrel - hafenfest live");

		SetDaten ohne = set(2017, 0, SPAETER);
		assertThat(ohne.artists()).isEmpty();
		assertThat(ohne.anzeigetitel()).isEqualTo("warm up mix vom sommerfest");
	}

	@Test
	void tracksNachPositionUndDauer() {
		SetDaten album = set(2010, 0, SPAETER);
		assertThat(album.tracks()).hasSize(7);
		assertThat(album.tracks()).extracting(Track::pos).isSorted();
		assertThat(album.dauer()).isEqualTo(album.tracks().stream().mapToLong(Track::dauer).sum()).isPositive();
	}

	@Test
	void deaktivierteUnbekannteUndAndereNodes() {
		Map<Integer, SetLesedaten> daten = leser.lade(List.of(2020, 999_999, 1001), 0, NUTZER_SICHT, SPAETER);
		assertThat(daten).containsOnlyKeys(2020, 1001);
		assertThat(daten.get(2020).status()).isZero();
		assertThat(daten.get(2020).set()).isNotNull();

		SetLesedaten artist = daten.get(1001);
		assertThat(artist.typ()).isEqualTo("mischungxlartist");
		assertThat(artist.set()).isNull();
		assertThat(artist.begriffe()).extracting(Begriff::tid).containsExactlyInAnyOrder(20, 123);
	}

	@Test
	void votesOhneNutzerZaehlenNurInSchnittUndAnzahl() {
		dsl.insertInto(NODEVOTE, NODEVOTE.UID, NODEVOTE.NID, NODEVOTE.VOTE, NODEVOTE.TIMESTAMP)
				.values(3, 2016, 4, 1792200000).values(99_999, 2016, 1, 1792200001).execute();
		try {
			SetDaten set = set(2016, 3, SPAETER);
			assertThat(set.voteAnzahl()).isEqualTo(2);
			assertThat(set.voteSchnitt()).isEqualByComparingTo(new BigDecimal("2.5"));
			assertThat(set.votes()).extracting(Vote::uid).containsExactly(3);
			assertThat(set.meinVote()).isEqualTo(4);
		}
		finally {
			dsl.deleteFrom(NODEVOTE).where(NODEVOTE.NID.eq(2016)).execute();
		}
	}

	@Test
	void kommentarSicht() {
		dsl.insertInto(COMMENTS, COMMENTS.CID, COMMENTS.PID, COMMENTS.NID, COMMENTS.UID, COMMENTS.SUBJECT, COMMENTS.COMMENT,
						COMMENTS.HOSTNAME, COMMENTS.TIMESTAMP, COMMENTS.STATUS, COMMENTS.FORMAT, COMMENTS.THREAD, COMMENTS.NAME,
						COMMENTS.MAIL, COMMENTS.HOMEPAGE)
				.values(900, 0, 2001, 4, "versteckt", "unveröffentlicht", "127.0.0.1", 1792600000, (short) 1, (short) 1,
						"02/", "madmin", "madmin@example.org", "")
				.execute();
		try {
			assertThat(leser.lade(List.of(2001), 2, NUTZER_SICHT, SPAETER).get(2001).set().kommentare())
					.extracting(SetLesedaten.Kommentar::cid).containsExactly(1);
			assertThat(leser.lade(List.of(2001), 4, new KommentarSicht(true, 1000), SPAETER).get(2001).set().kommentare())
					.as("Admin: alle, neueste zuerst").extracting(SetLesedaten.Kommentar::cid).containsExactly(900, 1);
			assertThat(leser.lade(List.of(2001), 4, new KommentarSicht(true, 1), SPAETER).get(2001).set().kommentare())
					.extracting(SetLesedaten.Kommentar::cid).containsExactly(900);
		}
		finally {
			dsl.deleteFrom(COMMENTS).where(COMMENTS.CID.eq(900)).execute();
		}
	}

	@Test
	void vieleSetsAufEinmal() {
		Map<Integer, SetLesedaten> alle = leser.lade(
				java.util.stream.IntStream.rangeClosed(2001, 2020).boxed().toList(), 2, NUTZER_SICHT, SPAETER);
		assertThat(alle).hasSize(20);
		assertThat(alle.get(2015).set().gemerkt()).isTrue();
		assertThat(alle.get(2015).set().artists()).extracting(ArtistKurz::nid).containsExactly(1001, 1002);
	}

	private SetDaten set(int nid, int uid, long jetzt) {
		SetLesedaten daten = leser.lade(List.of(nid), uid, NUTZER_SICHT, jetzt).get(nid);
		assertThat(daten).isNotNull();
		assertThat(daten.set()).isNotNull();
		return daten.set();
	}
}
