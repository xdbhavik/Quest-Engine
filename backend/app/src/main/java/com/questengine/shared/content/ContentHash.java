package com.questengine.shared.content;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** The hash by which a person's approval names the file it is for. The scripts in {@code scripts/content} write it. */
public final class ContentHash {

    private ContentHash() {
    }

    /** SHA-256 without carriage returns, so that a checkout with Windows line endings has the same hash. */
    public static String of(byte[] file) {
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
}
