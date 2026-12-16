package ch.usi.partyboxbe.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Scala di PROJECT_SPECS §6b. */
class AlcoholScaleTests {

    @ParameterizedTest(name = "{0} mV → {1} mg/l")
    @CsvSource({
        "0,    0.00",   // sotto la baseline: mai negativo
        "200,  0.00",   // aria pulita
        "350,  0.10",
        "1234, 0.69",
        "3200, 2.00",
        "3300, 2.07",   // fondo scala
    })
    void millivoltsToMgPerLiter(int mv, double mgL) {
        assertThat(AlcoholScale.mgPerLiter(mv)).isEqualTo(mgL);
    }

    @ParameterizedTest(name = "{0} mg/l → {1}")
    @CsvSource({
        // punti della tabella
        "0.00, 0", "0.10, 5", "0.25, 12", "0.40, 20", "0.75, 35", "1.25, 60", "1.75, 85", "2.00, 100",
        // interpolazione e oltre il massimo
        "0.05, 3", "0.69, 32", "1.00, 48", "2.07, 100", "5.00, 100",
    })
    void mgPerLiterToPercent(double mgL, int percent) {
        assertThat(AlcoholScale.percent(mgL)).isEqualTo(percent);
    }

    @Test
    void readingCombinesBoth() {
        assertThat(AlcoholScale.fromMillivolts(1234)).isEqualTo(new AlcoholScale.Reading(0.69, 32));
    }

    @Test
    void percentNeverDecreasesWithMillivolts() {
        int previous = 0;
        for (int mv = 0; mv <= 3300; mv += 10) {
            int p = AlcoholScale.fromMillivolts(mv).percent();
            assertThat(p).isGreaterThanOrEqualTo(previous).isBetween(0, 100);
            previous = p;
        }
    }

    @Test
    void millivoltsIsTheInverseForTwoDecimals() {
        for (int cents = 0; cents <= 206; cents++) {
            double mgL = cents / 100.0;
            int mv = AlcoholScale.millivolts(mgL);
            assertThat(mv).isBetween(200, 3300);
            assertThat(AlcoholScale.mgPerLiter(mv)).isEqualTo(mgL);
        }
    }
}
