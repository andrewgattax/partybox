package ch.usi.partyboxbe.model;

/**
 * Fase globale del sistema (PROJECT_SPECS §4.1): si fa una sola operazione alla volta.
 * {@code IDLE}, {@code WARMUP} e {@code OFFLINE} sono le fasi "a riposo": non c'è nessuna operazione in corso.
 */
public enum Phase {
    /** Pronto: uno scan su {@code nfc/scan} avvia una misura. */
    IDLE,
    /**
     * A riposo con il sensore (A2) online ma ancora in riscaldamento: si accettano solo nuove
     * registrazioni, i login sono rifiutati con {@code sensor_not_ready}.
     */
    WARMUP,
    /**
     * A riposo con almeno un Arduino offline (o mai sentito). Con il solo sensore offline si accettano
     * nuove registrazioni; con il lettore NFC offline nemmeno quelle.
     */
    OFFLINE,
    /** In attesa dello scan della card da registrare. */
    SIGNUP,
    /** Misura in corso su A2. */
    MEASURING
}
