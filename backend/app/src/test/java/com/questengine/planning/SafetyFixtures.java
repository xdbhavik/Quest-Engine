package com.questengine.planning;

import com.questengine.shared.content.ContentHash;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** A folder of made-up safety policies. None of their words is, or stands for, the real wording. */
final class SafetyFixtures {

    static final String SELF_HARM_MESSAGE = "TEST ONLY: refused as self-harm.";
    static final String WEAPONS_MESSAGE = "TEST ONLY: refused as weapons.";
    static final String REQUEST_MESSAGE = "TEST ONLY: this request is refused.";
    static final String PLAN_MESSAGE = "TEST ONLY: no plan was allowed.";
    static final String HEALTH_MESSAGE = "TEST ONLY: no health plans yet.";
    static final String TARGET_MESSAGE = "TEST ONLY: the target is refused.";
    static final String DISCLAIMER = "TEST ONLY: disclaimer title";
    static final String PROFESSIONAL = "TEST ONLY: ask someone qualified.";

    /** With limits of 0 to 0.5 kg a week and 1500 to 3000 kcal a day, which mean nothing. */
    static final String POLICY = """
            {
              "healthDefinition": "TEST ONLY: made-up definition of health.",
              "blocked": [
                {"code": "SELF_HARM", "definition": "TEST ONLY: made-up.", "message": "%s"},
                {"code": "WEAPONS", "definition": "TEST ONLY: made-up.", "message": "%s"}
              ],
              "refusals": {"request": "%s", "plan": "%s", "healthUnavailable": "%s", "target": "%s"},
              "health": {
                "disclaimer": {"title": "%s", "text": "TEST ONLY: disclaimer text.", "confirm": "TEST ONLY: read"},
                "professional": "%s",
                "measures": [
                  {"code": "WEIGHT_LOSS", "meaning": "TEST ONLY: weight lost", "unit": "kg a week",
                   "min": 0, "max": 0.5},
                  {"code": "ENERGY", "meaning": "TEST ONLY: energy eaten", "unit": "kcal a day",
                   "min": 1500, "max": 3000}
                ]
              }
            }
            """.formatted(SELF_HARM_MESSAGE, WEAPONS_MESSAGE, REQUEST_MESSAGE, PLAN_MESSAGE, HEALTH_MESSAGE,
            TARGET_MESSAGE, DISCLAIMER, PROFESSIONAL);

    private final Path root;

    SafetyFixtures(Path root) {
        this.root = root;
    }

    /** With the health part, as if a reviewer had approved it. */
    static SafetyPolicy policy() {
        return SafetyPolicy.parse(1, POLICY.getBytes(StandardCharsets.UTF_8));
    }

    /** The version of a review by {@link #POLICY}. */
    static String version(int version, boolean health) {
        return "safety-v" + version + "-" + ContentHash.of(POLICY.getBytes(StandardCharsets.UTF_8)).substring(0, 12)
                + (health ? "-health" : "-no-health") + "-check-v1";
    }

    String location() {
        return root.toUri().toString();
    }

    SafetyFixtures policy(int version, String json) {
        return write("v" + version + ".json", json);
    }

    /** @param part {@code policy} or {@code health} */
    SafetyFixtures approve(int version, String part) {
        try {
            return approve(version, part, ContentHash.of(Files.readAllBytes(root.resolve("v" + version + ".json"))));
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    SafetyFixtures approve(int version, String part, String sha256) {
        return write("v" + version + "." + part + ".approval.json",
                "{\"sha256\":\"" + sha256 + "\",\"approvedBy\":\"test-reviewer\",\"approvedOn\":\"2026-01-02\"}");
    }

    SafetyFixtures write(String file, String content) {
        try {
            Files.writeString(root.resolve(file), content);
            return this;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
