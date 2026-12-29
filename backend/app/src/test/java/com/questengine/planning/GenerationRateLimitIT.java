package com.questengine.planning;

import static com.questengine.planning.Jobs.input;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.questengine.PostgresContainer;
import com.questengine.shared.error.ApiException;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** The limits on asking for plans, with the values that ship: 5 an hour for a user and 20 for an address. */
@SpringBootTest(properties = "quest-engine.jobs.sweep=1h")
@Import(PostgresContainer.class)
class GenerationRateLimitIT {

    @Autowired
    private GenerationRateLimit limit;
    @Autowired
    private JobService jobs;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private TransactionTemplate transaction;

    @BeforeEach
    @AfterEach
    void clear() {
        jdbc.sql("DELETE FROM rate_limit_counters").update();
        Jobs.clear(jdbc);
    }

    @Test
    void aUserIsLimitedFromAllAddressesTogether() {
        UUID user = UUID.randomUUID();
        for (int i = 1; i <= 5; i++) {
            limit.check("192.0.2." + i, user);
        }

        assertRefused("192.0.2.6", user);
        limit.check("192.0.2.6", UUID.randomUUID());
    }

    @Test
    void anAddressIsLimitedForAllItsUsersTogether() {
        for (int i = 0; i < 20; i++) {
            limit.check("192.0.2.1", UUID.randomUUID());
        }

        UUID user = UUID.randomUUID();
        assertRefused("192.0.2.1", user);
        limit.check("192.0.2.2", user);
    }

    @Test
    void aUserPastTheirLimitDoesNotUseUpTheirAddresssLimit() {
        UUID eager = UUID.randomUUID();
        for (int i = 0; i < 5; i++) {
            limit.check("192.0.2.1", eager);
        }
        for (int i = 0; i < 20; i++) {
            assertRefused("192.0.2.1", eager);
        }

        // Only the five that were let through count, so the rest of the school has fifteen.
        for (int i = 0; i < 15; i++) {
            limit.check("192.0.2.1", UUID.randomUUID());
        }
        assertRefused("192.0.2.1", UUID.randomUUID());
    }

    @Test
    void itIsCountedApartFromTheAllowance() {
        UUID ann = Jobs.user(jdbc, "ann");
        for (int i = 0; i < 5; i++) {
            limit.check("192.0.2.1", ann);
        }
        assertRefused("192.0.2.1", ann);
        assertThat(jdbc.sql("SELECT count(*) FROM ai_allowances").query(Integer.class).single()).isZero();

        // And a job counts against the allowance only.
        Jobs.clear(jdbc);
        jdbc.sql("DELETE FROM rate_limit_counters").update();
        jobs.submit(Jobs.user(jdbc, "bob"), JobKind.GENERATE, input("{}"), "k");
        assertThat(jdbc.sql("SELECT count(*) FROM rate_limit_counters").query(Integer.class).single()).isZero();
    }

    @Test
    void itRefusesToRunInsideATransaction() {
        assertThatThrownBy(() -> transaction.executeWithoutResult(
                status -> limit.check("192.0.2.1", UUID.randomUUID()))).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.sql("SELECT count(*) FROM rate_limit_counters").query(Integer.class).single()).isZero();
    }

    private void assertRefused(String address, UUID user) {
        assertThatThrownBy(() -> limit.check(address, user)).isInstanceOfSatisfying(ApiException.class, ex -> {
            assertThat(ex.status().value()).isEqualTo(429);
            assertThat(ex.error().code()).isEqualTo("TOO_MANY_REQUESTS");
            assertThat(ex.error().details()).containsKey("retryAfterSeconds");
        });
    }
}
