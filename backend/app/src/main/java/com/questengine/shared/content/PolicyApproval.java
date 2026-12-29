package com.questengine.shared.content;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

/**
 * A person's approval of one policy file, written beside it by {@code approve-policy.sh} or {@code approve-safety.sh} in
 * {@code scripts/content}. It names the file by its hash, so any later edit voids it.
 */
public record PolicyApproval(String sha256, String approvedBy, LocalDate approvedOn) {

    public static final int MAX_BYTES = 4 * 1024;

    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._ -]{1,80}");
    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    /** The file, before its values are checked. */
    private record Fields(String sha256, String approvedBy, String approvedOn) {
    }

    /** @throws IllegalArgumentException saying what is wrong */
    public static PolicyApproval parse(byte[] file) {
        if (file.length > MAX_BYTES) {
            throw new IllegalArgumentException("its approval is larger than " + MAX_BYTES + " bytes");
        }
        Fields fields;
        try {
            fields = JSON.readValue(file, Fields.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("its approval is not valid: " + ex.getOriginalMessage());
        } catch (IOException ex) {
            throw new IllegalArgumentException("its approval cannot be read: " + ex.getMessage());
        }
        if (fields == null || fields.sha256() == null || !SHA_256.matcher(fields.sha256()).matches()) {
            throw new IllegalArgumentException("its approval needs a sha256 of 64 lowercase hex digits");
        }
        if (fields.approvedBy() == null || fields.approvedBy().isBlank()
                || !NAME.matcher(fields.approvedBy()).matches()) {
            throw new IllegalArgumentException("its approval needs the name of who approved it");
        }
        try {
            return new PolicyApproval(fields.sha256(), fields.approvedBy(),
                    LocalDate.parse(String.valueOf(fields.approvedOn())));
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("its approval needs an approvedOn date such as 2026-01-31");
        }
    }
}
