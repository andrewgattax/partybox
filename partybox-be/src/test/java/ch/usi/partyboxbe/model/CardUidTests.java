package ch.usi.partyboxbe.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.usi.partyboxbe.exception.InvalidDeviceMessageException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class CardUidTests {

    @ParameterizedTest(name = "\"{0}\" → {1}")
    @CsvSource(delimiter = '|', value = {
        "04A1B2C3                       | 04A1B2C3",
        "04a1b2c3                       | 04A1B2C3",
        "04:A1:B2:C3                    | 04A1B2C3",
        "04-a1-b2-c3-d4-e5-f6           | 04A1B2C3D4E5F6",
        "' 04 A1 B2 C3 D4 E5 F6 '       | 04A1B2C3D4E5F6",
        "04A1B2C3D4E5F6071829           | 04A1B2C3D4E5F6071829",
    })
    void normalizesValidUids(String raw, String expected) {
        assertThat(CardUid.of(raw).value()).isEqualTo(expected);
    }

    @ParameterizedTest(name = "\"{0}\" rifiutato")
    @NullAndEmptySource
    @ValueSource(strings = {
        "   ",
        "04A1B2",                    // 3 byte
        "04A1B2C3D4",                // 5 byte
        "04A1B2C3D4E5F607",          // 8 byte
        "04A1B2C3D4E5F60718293A4B",  // 12 byte
        "GGA1B2C3",                  // non esadecimale
        "04_A1_B2_C3",               // separatore non ammesso
    })
    void rejectsInvalidUids(String raw) {
        assertThatThrownBy(() -> CardUid.of(raw)).isInstanceOf(InvalidDeviceMessageException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"04a1b2c3", "04:A1:B2:C3"})
    void constructorRequiresCanonicalForm(String notCanonical) {
        assertThatThrownBy(() -> new CardUid(notCanonical)).isInstanceOf(InvalidDeviceMessageException.class);
    }
}
