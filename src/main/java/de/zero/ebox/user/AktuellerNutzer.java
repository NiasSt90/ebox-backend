package de.zero.ebox.user;

import java.util.Set;

/**
 * Der Nutzer, der den aktuellen Request stellt.
 *
 * <p>In Controllern als Methodenparameter verfügbar (siehe {@link AktuellerNutzerArgumentResolver}).
 * Anonyme Aufrufe sind vorerst erlaubt und als {@link #ANONYM} erkennbar; verschärft wird erst beim
 * Umschalten eines Endpunkts (Auth-Strategie, „Zugriff verschärfen“).
 *
 * @param uid Drupal-uid ({@code users.uid}); 0 bei anonymen Aufrufen wie in Drupal
 * @param name Drupal-Nutzername; leer bei anonymen Aufrufen
 * @param rollen aus den Drupal-Rollen abgeleitete Rollen, siehe {@link Rolle#ausDrupalRollen}
 * @param anmeldeweg woran der Nutzer erkannt wurde
 */
public record AktuellerNutzer(int uid, String name, Set<Rolle> rollen, Anmeldeweg anmeldeweg) {

	public static final AktuellerNutzer ANONYM = new AktuellerNutzer(0, "", Set.of(), Anmeldeweg.ANONYM);

	public AktuellerNutzer {
		rollen = Set.copyOf(rollen);
	}

	public boolean istAnonym() {
		return anmeldeweg == Anmeldeweg.ANONYM;
	}

	public boolean hatRolle(Rolle rolle) {
		return rollen.contains(rolle);
	}
}
