package ch.usi.partyboxbe.model;

/** Fase globale del sistema (PROJECT_SPECS §4.1): si fa una sola operazione alla volta. */
public enum Phase {
    /** Pronto: uno scan su {@code nfc/scan} avvia una misura. */
    IDLE,
    /** In attesa dello scan della card da registrare. */
    SIGNUP,
    /** Misura in corso su A2. */
    MEASURING
}
