package com.questengine.blueprint;

import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;

/**
 * A web address that is safe to store and to link to: {@code http} or {@code https} with a host and no user name or
 * password. The value is checked exactly as sent, without trimming. The server never fetches it.
 */
@Target({FIELD, PARAMETER})
@Retention(RUNTIME)
@Constraint(validatedBy = HttpUrlValidator.class)
@interface HttpUrl {

    String message() default "must be an http or https web address";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
