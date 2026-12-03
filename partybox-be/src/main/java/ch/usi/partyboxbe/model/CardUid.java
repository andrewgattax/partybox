package ch.usi.partyboxbe.model;

import ch.usi.partyboxbe.exception.InvalidDeviceMessageException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * UID di una card NFC in forma canonica: esadecimale maiuscolo senza separatori.
 * Accetta UID da 4, 7 o 10 byte (8, 14 o 20 cifre esadecimali), come da ISO 14443.
 */
public record CardUid(String value) {

    private static final Pattern CANONICAL = Pattern.compile("^[0-9A-F]{8}([0-9A-F]{6}){0,2}$");
    private static final Pattern SEPARATORS = Pattern.compile("[\\s:\\-]");

    public CardUid {
        if (value == null || !CANONICAL.matcher(value).matches()) {
            throw new InvalidDeviceMessageException("UID della card non valido");
        }
    }

    /**
     * Normalizza un UID così come arriva dal lettore: toglie spazi, {@code :} e {@code -},
     * converte in maiuscolo e valida. Es. {@code "04:a1:b2:c3"} → {@code "04A1B2C3"}.
     *
     * @throws InvalidDeviceMessageException se l'UID è nullo o non ha un formato valido
     */
    public static CardUid of(String raw) {
        if (raw == null) {
            throw new InvalidDeviceMessageException("UID della card mancante");
        }
        return new CardUid(SEPARATORS.matcher(raw).replaceAll("").toUpperCase(Locale.ROOT));
    }

    @Override
    public String toString() {
        return value;
    }
}
