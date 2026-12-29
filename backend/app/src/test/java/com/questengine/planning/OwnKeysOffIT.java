package com.questengine.planning;

import static com.questengine.ApiClient.assertError;
import static com.questengine.ApiClient.body;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import com.questengine.PostgresContainer;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;

/** A provider is switched on, but there is no secret to encrypt keys with. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"management.server.port=0",
        "quest-engine.jobs.sweep=1h", "quest-engine.own-keys.providers=groq", "USER_KEYS_SECRET_V1="})
@Import(PostgresContainer.class)
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class OwnKeysOffIT {

    @LocalServerPort
    private int port;
    @Autowired
    private OwnKeyRotation rotation;
    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    @AfterEach
    void clear() {
        jdbc.sql("DELETE FROM rate_limit_counters").update();
        jdbc.sql("DELETE FROM spring_session").update();
        Jobs.clear(jdbc);
    }

    @Test
    void withoutASecretTheFeatureIsOffAndSaysSo(CapturedOutput output) throws Exception {
        ApiClient ann = SignIn.with(port, "ann");

        assertError(ann.put("/api/me/ai-keys/groq", Map.of("key", "made-up-key")), 503, "OWN_KEYS_UNAVAILABLE");
        assertThat(ann.get("/api/me/ai-keys").body()).isEqualTo("[]");
        assertThat(ann.delete("/api/me/ai-keys/groq").statusCode()).isEqualTo(204);
        assertThat(body(ann.get("/api/ai-models"))).isEqualTo(Jobs.input("{\"ours\": [], \"own\": []}"));
        rotation.rotate();
        assertThat(output.getAll()).contains("there is no secret to encrypt them with");
    }
}
