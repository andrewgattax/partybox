package ch.usi.partyboxbe.dto.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Nome o cognome di un utente: obbligatorio e al massimo 100 caratteri
 * (come le colonne {@code first_name} / {@code last_name}).
 */
@NotBlank
@Size(max = 100)
@Constraint(validatedBy = {})
@Documented
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
public @interface PersonName {

    String message() default "nome non valido";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
