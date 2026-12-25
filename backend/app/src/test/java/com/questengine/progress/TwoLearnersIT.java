package com.questengine.progress;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.questengine.ApiClient;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Two learners on one curated version get different plans from their own answers, without copying the roadmap. */
class TwoLearnersIT extends EnrollmentApiTest {

    @Test
    void oneVersionGivesEachLearnerTheirOwnPlan() throws Exception {
        UUID roadmap = curated();
        ApiClient ann = signIn("ann");
        ApiClient bob = signIn("bob");
        JsonNode detail = detail(ann, roadmap);
        LocalDate today = LocalDate.now(ZoneId.of("UTC"));
        Map<String, Object> experienced = body(detail, "ADVANCED");
        experienced.put("confirmedNodeKeys", List.of(key(detail, 0)));
        Map<String, Object> busy = body(detail, "BEGINNER");
        busy.putAll(Map.of("dailyMinutes", 10, "targetDate", today.toString(), "language", "fr"));

        String hers = start(ann, roadmap, experienced);
        String his = start(bob, roadmap, busy);

        JsonNode first = read(ann, hers);
        JsonNode second = read(bob, his);
        assertThat(first.get("versionId")).isEqualTo(second.get("versionId"));
        assertThat(first.at("/nodes/0/state").asText()).isEqualTo("CREDITED");
        assertThat(first.at("/nodes/1/state").asText()).isEqualTo("AVAILABLE");
        assertThat(first.at("/nodes/1/resourceFit").asText()).isEqualTo("FITS");
        assertThat(first.at("/pace/requiredMinutes").asInt()).isEqualTo(30);
        assertThat(first.at("/pace/shortfallMinutes").asInt()).isZero();
        assertThat(second.at("/nodes/0/state").asText()).isEqualTo("AVAILABLE");
        assertThat(second.at("/nodes/1/state").asText()).isEqualTo("LOCKED");
        assertThat(second.at("/nodes/1/resourceFit").asText()).isEqualTo("NONE_FIT");
        assertThat(second.at("/pace/requiredMinutes").asInt()).isEqualTo(60);
        assertThat(second.at("/pace/shortfallMinutes").asInt()).isEqualTo(50);
        assertThat(second.at("/pace/finishDate").asText()).isEqualTo(today.plusDays(5).toString());
        assertThat(second.at("/pace/goalsThatFit")).isEmpty();
        assertThat(count("roadmap_versions")).isEqualTo(1);

        // One learner's change leaves the other's plan alone.
        assertThat(bob.patch("/api/enrollments/" + his, Map.of("dailyMinutes", 60)).statusCode()).isEqualTo(200);
        assertThat(read(bob, his).at("/pace/finishDate").asText()).isEqualTo(today.toString());
        assertThat(read(ann, hers)).isEqualTo(first);
    }
}
