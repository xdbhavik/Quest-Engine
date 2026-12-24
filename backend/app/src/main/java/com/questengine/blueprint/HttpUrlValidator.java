package com.questengine.blueprint;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Pattern;

/** A missing value is left to {@code @NotNull}. */
public class HttpUrlValidator implements ConstraintValidator<HttpUrl, String> {

    static final int MAX_LENGTH = 1000;

    /** A name or a bracketed IPv6 address, then optionally a port. It has no room for a user name. */
    private static final Pattern HOST_AND_PORT =
            Pattern.compile("([A-Za-z0-9._~-]*[A-Za-z0-9][A-Za-z0-9._~-]*|\\[[0-9A-Fa-f:.]+])(:[0-9]{0,5})?");

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        return value == null || isWebAddress(value);
    }

    private static boolean isWebAddress(String value) {
        // Printable ASCII only: no spaces, control characters or look-alike letters. A browser reads a backslash as
        // a slash, so it is refused too.
        if (value.length() > MAX_LENGTH || value.chars().anyMatch(c -> c <= 0x20 || c >= 0x7F || c == '\\')) {
            return false;
        }
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            String authority = uri.getRawAuthority();
            return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    && authority != null && HOST_AND_PORT.matcher(authority).matches();
        } catch (URISyntaxException ex) {
            return false;
        }
    }
}
