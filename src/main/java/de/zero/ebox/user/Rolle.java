package de.zero.ebox.user;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;

/**
 * Rollen im Sinne des Glossars (Nutzer, Uploader, Admin).
 *
 * <p>Bis zur Einführung von Keycloak (Auth-Strategie, Etappe 2) werden sie aus den Drupal-Rollen
 * abgeleitet, siehe {@link #ausDrupalRollen(Collection)}.
 */
public enum Rolle {

	/** Darf hören, voten und bookmarken (Drupal-Rolle {@code mischungxl}). */
	NUTZER,

	/**
	 * Darf eigene Sets anlegen und pflegen. In Drupal gibt es dafür <b>keine</b> eigene Rolle; die
	 * Rolle entsteht erst mit Keycloak bzw. dem Ticket „Upload durch Nutzer“. Aus Drupal wird sie
	 * deshalb nie abgeleitet.
	 */
	UPLOADER,

	/** Pflegt Sets und Artists, verwaltet Nutzer (Drupal-Rollen {@code m-admin} und {@code admin}). */
	ADMIN;

	/**
	 * Bildet Drupal-Rollennamen (Tabelle {@code role}) auf Rollen ab:
	 * <ul>
	 * <li>{@code mischungxl} → {@link #NUTZER}</li>
	 * <li>{@code m-admin} oder {@code admin} → {@link #ADMIN} und zusätzlich {@link #NUTZER}, weil ein
	 * Admin laut Glossar ein Nutzer mit zusätzlichen Rechten ist (in Drupal hat {@code m-admin} alle
	 * Rechte von {@code mischungxl})</li>
	 * <li>alle anderen ({@code authenticated user}, {@code mischungxl-score}, …) → nichts</li>
	 * </ul>
	 * Gemappt wird über den Namen, nicht über die rid, weil die Namen der fachliche Schlüssel sind.
	 */
	public static Set<Rolle> ausDrupalRollen(Collection<String> drupalRollen) {
		EnumSet<Rolle> rollen = EnumSet.noneOf(Rolle.class);
		for (String drupalRolle : drupalRollen) {
			switch (drupalRolle) {
				case "mischungxl" -> rollen.add(NUTZER);
				case "m-admin", "admin" -> {
					rollen.add(ADMIN);
					rollen.add(NUTZER);
				}
				default -> {
					// keine Entsprechung
				}
			}
		}
		return Set.copyOf(rollen);
	}
}
