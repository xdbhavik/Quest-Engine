package com.questengine.identity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record LoginRequest(
        @NotBlank @Size(max = 254) @Pattern(regexp = Credentials.ASCII, message = "must use ASCII characters")
        String email,
        @NotBlank @MaxUtf8Bytes(Credentials.MAX_PASSWORD_BYTES)
        String password) {

    LoginRequest {
        email = Credentials.normalize(email);
    }

    /** The password must never reach a log. */
    @Override
    public String toString() {
        return "LoginRequest[password=***]";
    }
}
