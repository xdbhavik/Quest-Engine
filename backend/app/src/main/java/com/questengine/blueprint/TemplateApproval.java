package com.questengine.blueprint;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * A reviewer's approval of one template file (task 1.5.7), written by {@code scripts/content/approve.sh} beside it as
 * {@code v<n>.approval.json}. It names the file by its hash, so any later edit voids it.
 */
record TemplateApproval(String sha256, String approvedBy, LocalDate approvedOn, LocalDate linksCheckedOn) {

    static final int MAX_BYTES = 4 * 1024;
    static final int MAX_NAME = 80;

    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");

    /** The file, before its values are checked. */
    private record Fields(String sha256, String approvedBy, String approvedOn, String linksCheckedOn) {
    }

    static TemplateApproval parse(byte[] file) {
        Fields fields = TemplateJson.read(file, MAX_BYTES, Fields.class);
        if (fields.sha256() == null || !SHA_256.matcher(fields.sha256()).matches()) {
            throw new TemplateException("sha256 must be 64 lowercase hex digits");
        }
        String name = PlainText.line(fields.approvedBy(), MAX_NAME);
        if (name == null || name.isEmpty() || name.length() > MAX_NAME) {
            throw new TemplateException("approvedBy must be a name of at most " + MAX_NAME + " characters");
        }
        return new TemplateApproval(fields.sha256(), name, date("approvedOn", fields.approvedOn()),
                date("linksCheckedOn", fields.linksCheckedOn()));
    }

    /**
     * The hash that names a template file. Carriage returns are left out, so that a checkout with Windows line endings
     * has the same hash. Inside a JSON string they can only be written escaped, so no value changes.
     */
    static String hash(byte[] file) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (byte each : file) {
                if (each != '\r') {
                    digest.update(each);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static LocalDate date(String field, String value) {
        // Only the plain form, since LocalDate also takes years of more than four digits.
        if (value != null && value.length() == 10) {
            try {
                return LocalDate.parse(value);
            } catch (DateTimeParseException ex) {
                // Reported below.
            }
        }
        throw new TemplateException(field + " must be a date such as 2026-01-31");
    }
}
