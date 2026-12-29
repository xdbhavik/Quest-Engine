package com.questengine.identity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record RegisterRequest(
        @NotBlank @AsciiEmail @Size(max = 254) @Pattern(regexp = Credentials.ASCII, message = "must use ASCII characters")
        String email,
        @NotNull @Pattern(regexp = "[a-z0-9_-]{3,30}",
                message = "must be 3 to 30 letters, digits, underscores or hyphens")
        String username,
        @NotNull @Size(min = Credentials.MIN_PASSWORD_LENGTH) @MaxUtf8Bytes(Credentials.MAX_PASSWORD_BYTES)
        String password,
        @RegionTimezone
        String timezone,
        // Required while there is a policy in force, which AccountService checks.
        Integer acceptedPolicyVersion) {

    RegisterRequest {
        email = Credentials.normalize(email);
        username = Credentials.normalize(username);
    }

    /** The password must never reach a log. */
    @Override
    public String toString() {
        return "RegisterRequest[password=***]";
    }
}
