package ch.usi.partyboxbe.model;

/**
 * Fase globale del sistema (PROJECT_SPECS §4.1): si fa una sola operazione alla volta.
 * {@code IDLE} e {@code WARMUP} sono le fasi "a riposo": non c'è nessuna operazione in corso.
 */
public enum Phase {
    /** Pronto: uno scan su {@code nfc/scan} avvia una misura. */
    IDLE,
    /**
     * A riposo con il sensore (A2) online ma ancora in riscaldamento: si accettano solo nuove
     * registrazioni, i login sono rifiutati con {@code sensor_not_ready}.
     */
    WARMUP,
    /** In attesa dello scan della card da registrare. */
    SIGNUP,
    /** Misura in corso su A2. */
    MEASURING
}
