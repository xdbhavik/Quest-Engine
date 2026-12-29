package com.questengine.planning;

import static com.questengine.planning.Plans.plan;
import static com.questengine.planning.Plans.request;
import static com.questengine.planning.Plans.shareable;
import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.PostgresContainer;
import com.questengine.shared.config.QuestEngineProperties;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** The shared cache as it ships: switched off (task 2.2.7). */
@SpringBootTest
@Import(PostgresContainer.class)
class PlanCacheOffIT {

    private static final PlanVersions VERSIONS = new PlanVersions("model-1", "gen-1", "val-1", "safe-1");

    @Autowired
    private PlanCache cache;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private TransactionTemplate transaction;
    @Autowired
    private MeterRegistry meters;
    @Autowired
    private QuestEngineProperties properties;

    @AfterEach
    void clear() {
        jdbc.sql("DELETE FROM plan_cache").update();
        jdbc.sql("DELETE FROM cache_events").update();
    }

    @Test
    void nothingIsSharedOrServedOrCountedWhileItIsOff() {
        assertThat(properties.planCache().enabled()).isFalse();
        transaction.executeWithoutResult(status ->
                assertThat(cache.add(shareable(request("Learn Rust")), VERSIONS, shareable(plan()))).isEmpty());
        // One from before it was switched off.
        jdbc.sql("INSERT INTO plan_cache (topic, starting_level, language, cost, model, generator_version, "
                + "validation_version, safety_version, blueprint, expires_at) VALUES ('learn rust', 'BEGINNER', 'en', "
                + "'ANY', 'model-1', 'gen-1', 'val-1', 'safe-1', '{\"nodes\":[],\"edges\":[]}', "
                + "now() + interval '1 day')").update();

        transaction.executeWithoutResult(status ->
                assertThat(cache.find(shareable(request("Learn Rust")), VERSIONS)).isEmpty());

        assertThat(jdbc.sql("SELECT count(*) FROM cache_events").query(Integer.class).single()).isZero();
        assertThat(meters.find("quest_engine.plan.cache.lookups").counters())
                .hasSize(2).allSatisfy(counter -> assertThat(counter.count()).isZero());
    }

    @Test
    void whatExpiredIsRemovedAllTheSame() {
        jdbc.sql("INSERT INTO plan_cache (topic, starting_level, language, cost, model, generator_version, "
                + "validation_version, safety_version, blueprint, expires_at) VALUES ('learn rust', 'BEGINNER', 'en', "
                + "'ANY', 'model-1', 'gen-1', 'val-1', 'safe-1', '{}', now())").update();

        cache.removeExpired();

        assertThat(jdbc.sql("SELECT count(*) FROM plan_cache").query(Integer.class).single()).isZero();
    }
}
