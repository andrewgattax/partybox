package ch.usi.partyboxbe.exception;

import java.util.Locale;
import org.springframework.http.HttpStatus;

/**
 * Codici di errore applicativi. Lo status HTTP si usa solo per gli errori REST;
 * il {@link #code()} compare nel campo {@code code} del ProblemDetail.
 */
public enum ErrorCode {

    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Dati non validi"),
    MALFORMED_REQUEST(HttpStatus.BAD_REQUEST, "Richiesta malformata"),
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "Utente non trovato"),
    CARD_NOT_REGISTERED(HttpStatus.NOT_FOUND, "Card non registrata"),
    CARD_ALREADY_REGISTERED(HttpStatus.CONFLICT, "Card già registrata"),
    SYSTEM_BUSY(HttpStatus.CONFLICT, "Sistema occupato"),
    READER_OFFLINE(HttpStatus.CONFLICT, "Lettore NFC offline"),
    STALE_REQUEST(HttpStatus.CONFLICT, "Richiesta scaduta o non più valida"),
    INVALID_DEVICE_MESSAGE(HttpStatus.BAD_REQUEST, "Messaggio dispositivo non valido"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Errore interno");

    private final HttpStatus status;
    private final String title;

    ErrorCode(HttpStatus status, String title) {
        this.status = status;
        this.title = title;
    }

    public HttpStatus status() {
        return status;
    }

    /** Titolo leggibile, usato come {@code title} del ProblemDetail. */
    public String title() {
        return title;
    }

    /** Codice stabile in snake_case per i client, es. {@code system_busy}. */
    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }
}
