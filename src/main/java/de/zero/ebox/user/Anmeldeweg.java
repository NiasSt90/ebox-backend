package de.zero.ebox.user;

/** Woran ebox-backend den aktuellen Nutzer erkannt hat. */
public enum Anmeldeweg {

	/** Drupal-Session-Cookie ({@code SESS…}) mit gültiger Zeile in {@code sessions}. */
	SESSION,

	/** Query-Parameter {@code token} mit gültigem Eintrag in {@code tokenauth_tokens}. */
	TOKEN,

	/** Weder gültige Session noch Token. */
	ANONYM
}
