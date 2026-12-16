package ch.usi.partyboxbe.exception;

/** Registrazione rifiutata: il lettore NFC (A1) è offline, nessuna card potrebbe essere scansionata. */
public class ReaderOfflineException extends PartyboxException {

    public ReaderOfflineException() {
        super(ErrorCode.READER_OFFLINE, "Impossibile avviare la registrazione: il lettore NFC è offline");
    }
}
