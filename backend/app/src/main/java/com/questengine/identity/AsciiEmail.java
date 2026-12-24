package com.questengine.identity;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.hibernate.validator.internal.constraintvalidators.bv.EmailValidator;

/**
 * {@code @Email} for short ASCII text only. Constraints on a field all run, in no set order, and on long non-ASCII
 * domains Hibernate's check throws, so it must not see them.
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = AsciiEmail.Validator.class)
@interface AsciiEmail {

    String message() default "{jakarta.validation.constraints.Email.message}";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<AsciiEmail, String> {

        private static final int MAX_LENGTH = 254;

        private final EmailValidator email = new EmailValidator();

        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            return value == null
                    || value.length() <= MAX_LENGTH && Credentials.isAscii(value) && email.isValid(value, context);
        }
    }
}
