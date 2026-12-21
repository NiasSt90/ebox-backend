package de.zero.ebox.set;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DJs eines Sets nach der Artist-Erkennung (mehrere-djs/01): Reihenfolge nach erster Position im Titel (Haupt-DJ vorn),
 * und erwähnte DJs aus Tracklisten fallen weg.
 * <p>
 * Steht vor dem ersten „ - “ ein erkannter DJ (bei rssdl der Autor des Feeds), zählen DJs dahinter nur mit Signal:
 * davor „with“, „b2b“, „vs“, „versus“, „meets“, „guest(s)“, „guest mix (by)“, oder „&amp;“/„and“/„+“/„,“ direkt nach einem
 * schon gezählten DJ; dahinter „guest mix“/„guest set“. Verworfene Platzhalter werden wieder durch den Namen ersetzt.
 * Ohne DJ vor „ - “ bleibt alles wie bisher.
 */
final class DjReihenfolge {

	private static final Pattern PLATZHALTER = Pattern.compile("\\$\\{(\\d+)\\}");

	private static final Pattern SIGNAL_DAVOR = Pattern.compile(
			"(?i)(?:^|[^\\p{L}\\p{N}])(?:with|b2b|vs\\.?|versus|meets|special guests?|guests?|guest ?mix(?: by| with)?)\\s*:?\\s*$");

	private static final Pattern KETTE_DAVOR = Pattern.compile("(?i)\\$\\{(\\d+)\\}\\s*(?:&|and|\\+|,)\\s*$");

	private static final Pattern SIGNAL_DAHINTER = Pattern.compile("(?i)^\\s*(?:guest ?mix|guest set)(?:[^\\p{L}\\p{N}]|$)");

	private static final String TRENNER = " - ";

	private DjReihenfolge() {
	}

	record Ergebnis(String replacetitle, List<Integer> nids) {
	}

	/**
	 * @param replacetitle Titel mit Platzhaltern {@code ${nid}} aus {@code mxl_finde_artist_nids_fuer_title}
	 * @param nids gefundene Artists (Reihenfolge der SQL-Funktion)
	 * @param namen Titel der Artist-Nodes, für verworfene Platzhalter
	 */
	static Ergebnis ordnen(String replacetitle, List<Integer> nids, Map<Integer, String> namen) {
		Map<Integer, Integer> erstePosition = new LinkedHashMap<>();
		Matcher m = PLATZHALTER.matcher(replacetitle);
		while (m.find()) {
			int nid = Integer.parseInt(m.group(1));
			if (nids.contains(nid)) {
				erstePosition.putIfAbsent(nid, m.start());
			}
		}
		int trenner = replacetitle.indexOf(TRENNER);
		boolean djVorn = trenner >= 0 && erstePosition.values().stream().anyMatch(p -> p < trenner);

		Set<Integer> behalten = new LinkedHashSet<>();
		List<Integer> verworfen = new ArrayList<>();
		erstePosition.entrySet().stream().sorted(Map.Entry.<Integer, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
				.forEach(e -> {
					int nid = e.getKey();
					int pos = e.getValue();
					if (!djVorn || pos < trenner || mitSignal(replacetitle, nid, pos, trenner, behalten)) {
						behalten.add(nid);
					}
					else {
						verworfen.add(nid);
					}
				});
		// nicht im Titel (z. B. „va“): hinten, nach nid
		nids.stream().filter(n -> !erstePosition.containsKey(n)).sorted().forEach(behalten::add);

		String titel = replacetitle;
		for (int nid : verworfen) {
			titel = titel.replace("${" + nid + "}", namen.getOrDefault(nid, ""));
		}
		return new Ergebnis(titel, List.copyOf(behalten));
	}

	private static boolean mitSignal(String titel, int nid, int pos, int trenner, Set<Integer> behalten) {
		String davor = titel.substring(trenner + TRENNER.length(), pos);
		if (SIGNAL_DAVOR.matcher(davor).find()) {
			return true;
		}
		Matcher kette = KETTE_DAVOR.matcher(davor);
		if (kette.find() && behalten.contains(Integer.parseInt(kette.group(1)))) {
			return true;
		}
		String dahinter = titel.substring(pos + ("${" + nid + "}").length());
		return SIGNAL_DAHINTER.matcher(dahinter).find();
	}
}
