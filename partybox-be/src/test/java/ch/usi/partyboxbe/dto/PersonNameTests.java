package ch.usi.partyboxbe.dto;

import static org.assertj.core.api.Assertions.assertThat;

import ch.usi.partyboxbe.dto.validation.PersonName;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PersonNameTests {

    record Named(@PersonName String name) {}

    static jakarta.validation.ValidatorFactory factory;
    static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @Test
    void acceptsNormalName() {
        assertThat(validator.validate(new Named("Maria Grazia"))).isEmpty();
    }

    @Test
    void rejectsBlankNullAndTooLong() {
        assertThat(validator.validate(new Named("   "))).isNotEmpty();
        assertThat(validator.validate(new Named(null))).isNotEmpty();
        assertThat(validator.validate(new Named("x".repeat(101)))).isNotEmpty();
        assertThat(validator.validate(new Named("x".repeat(100)))).isEmpty();
    }
}
