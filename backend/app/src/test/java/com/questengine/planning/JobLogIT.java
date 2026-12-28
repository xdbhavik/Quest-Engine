package com.questengine.planning;

import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.PostgresContainer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;

/** Every line a job writes carries its ID, and none carries what the user typed. */
@SpringBootTest(properties = {"quest-engine.jobs.poll=50ms", "quest-engine.jobs.sweep=1h"})
@Import({PostgresContainer.class, FakeHandler.Beans.class})
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext
class JobLogIT {

    private static final String SECRET = "my private goal 7f3a";

    @Autowired
    private JobService jobs;
    @Autowired
    private JobSweeper sweeper;
    @Autowired
    private FakeHandler handler;
    @Autowired
    private JdbcClient jdbc;
    private UUID ann;

    @BeforeEach
    void account() {
        handler.reset();
        Jobs.clear(jdbc);
        ann = Jobs.user(jdbc, "ann");
    }

    @AfterEach
    void clear() {
        Jobs.clear(jdbc);
    }

    @Test
    void everyLineOfAJobCarriesItsIdAndNoneItsInput(CapturedOutput output) throws Exception {
        handler.will(job -> {
            LoggerFactory.getLogger(JobLogIT.class).info("Working in the handler");
            // An exception message often repeats what was being read.
            throw new IllegalStateException("cannot parse " + job.input());
        });

        UUID id = jobs.submit(ann, JobKind.GENERATE, input("{\"goal\":\"" + SECRET + "\"}"), "k").job().id();
        Await.until("the failure", () -> output.getOut().contains("ended: Retry")
                && lines(output, "ended: Retry").size() == 3);

        List<JsonNode> own = lines(output, "Queued a GENERATE job", "Working in the handler", "failed with",
                "ended: Retry");
        assertThat(own).hasSize(10)
                .allSatisfy(line -> assertThat(line.path("jobId").asText()).isEqualTo(id.toString()));
        assertThat(output.getAll()).doesNotContain(SECRET);
        assertThat(MDC.get(JobLog.KEY)).isNull();
    }

    @Test
    void theSweeperNamesEachJobItMoves(CapturedOutput output) throws Exception {
        UUID id = jobs.submit(ann, JobKind.REPLAN, input("{}"), "k").job().id();
        jdbc.sql("UPDATE generation_jobs SET deadline_at = now() - interval '1 second'").update();

        sweeper.sweep();

        assertThat(lines(output, "passed its deadline")).singleElement()
                .satisfies(line -> assertThat(line.path("jobId").asText()).isEqualTo(id.toString()));
        assertThat(MDC.get(JobLog.KEY)).isNull();
    }

    private static List<JsonNode> lines(CapturedOutput output, String... messages) {
        ObjectMapper json = new ObjectMapper();
        List<JsonNode> found = new ArrayList<>();
        output.getOut().lines().forEach(line -> {
            for (String message : messages) {
                if (line.startsWith("{") && line.contains(message)) {
                    try {
                        found.add(json.readTree(line));
                    } catch (java.io.IOException ex) {
                        throw new AssertionError(line, ex);
                    }
                    return;
                }
            }
        });
        return found;
    }
}
