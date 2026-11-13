/**
 * Hintergrundjobs (Entscheidung Hintergrundjobs): je Block ein Schalter {@code ebox.jobs.<block>.enabled}
 * (Default aus) als Gegenstück zu {@code MXL_JOBS_DISABLED} in Drupal; ShedLock sorgt dafür, dass ein Job je
 * Umgebung nur auf einer Instanz läuft.
 */
package de.zero.ebox.job;
