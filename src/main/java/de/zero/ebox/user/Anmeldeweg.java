package de.zero.ebox.user;

/** Woran ebox-backend den aktuellen Nutzer erkannt hat. */
public enum Anmeldeweg {

	/** Drupal-Session-Cookie ({@code SESS…}) mit gültiger Zeile in {@code sessions}. */
	SESSION,

	/** Query-Parameter {@code token} mit gültigem Eintrag in {@code tokenauth_tokens}. */
	TOKEN,

	/** {@code Authorization: Bearer} mit gültigem Keycloak-JWT (Auth-Etappe 3); gilt vor Session und Token. */
	JWT,

	/** Weder gültige Session noch Token. */
	ANONYM
}
