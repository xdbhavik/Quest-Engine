package com.questengine.planning;

import static com.questengine.ApiClient.assertError;
import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;

/**
 * The limit on a user's streams. The time limit is far longer than a test, so a stream only ends here because its job
 * did or its reader left, however slow the machine is.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"management.server.port=0",
        "quest-engine.jobs.poll=50ms", "quest-engine.jobs.sweep=1h", "quest-engine.jobs.heartbeat=200ms",
        "quest-engine.jobs.stream-limit=2m", "quest-engine.jobs.streams-per-user=2"})
@Import(PostgresContainer.class)
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext
@Timeout(60)
class JobStreamPlacesIT extends JobStreamSupport {

    @Test
    void aUserHoldsOnlySoManyStreamsAndGetsThePlaceBackWhenOneEnds() throws Exception {
        ApiClient ann = signIn("ann");
        UUID id = queue("ann");
        ApiClient bob = signIn("bob");
        UUID bobs = queue("bob");
        Events first = open(ann, id);
        Events second = open(ann, id);
        first.data();
        second.data();

        assertError(ann.get("/api/jobs/" + id + "/events"), 429, "TOO_MANY_REQUESTS");
        // Another user's places are their own.
        assertThat(open(bob, bobs).response.statusCode()).isEqualTo(200);

        jdbc.sql("UPDATE generation_jobs SET status = 'SUCCEEDED' WHERE id = ?").param(id).update();
        first.rest();
        second.rest();

        // Both places are free again: two streams of an unfinished job stay open together.
        UUID user = jdbc.sql("SELECT id FROM users WHERE username = 'ann'").query(UUID.class).single();
        UUID next = jobs.submit(user, JobKind.GENERATE, input("{\"goal\":\"next goal\"}"), "k2").job().id();
        assertThat(open(ann, next).response.statusCode()).isEqualTo(200);
        assertThat(open(ann, next).response.statusCode()).isEqualTo(200);
    }

    @Test
    void aReaderThatLeavesGivesItsPlaceBack(CapturedOutput output) throws Exception {
        ApiClient ann = signIn("ann");
        UUID id = queue("ann");
        Events first = open(ann, id);
        Events second = open(ann, id);
        first.data();
        second.data();

        first.close();

        // Noticed at a heartbeat.
        long start = System.nanoTime();
        int status = 0;
        while (status != 200 && System.nanoTime() - start < 30_000_000_000L) {
            Thread.sleep(100);
            status = open(ann, id).response.statusCode();
        }
        assertThat(status).isEqualTo(200);
        Thread.sleep(500);
        assertThat(output.getAll()).doesNotContain("\"level\":\"ERROR\"", "Unexpected error");
    }
}
