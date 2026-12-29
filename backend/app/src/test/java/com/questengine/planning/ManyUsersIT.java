package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.questengine.PostgresContainer;
import com.questengine.QuestEngineApplication;
import com.questengine.blueprint.StartingLevel;
import com.questengine.shared.error.ApiException;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Fifty users at once with keys of their own for every provider, on two instances with one database (task 2.4b.5). The
 * providers are slow, refuse, break down and are busy at random, and users change and remove their keys meanwhile.
 * Every call must carry the key of the user whose words are in it, and every plan must end with that user.
 */
@Testcontainers
class ManyUsersIT {

    private static final int USERS = 50;
    private static final int ROUNDS = 5;
    /** What a job that did not make a plan may say. */
    private static final Set<String> EXPECTED_FAILURES = Set.of("OWN_KEY_REFUSED", "OWN_KEY_MISSING",
            "MODEL_KEY_REFUSED", "MODEL_ERROR", "MODEL_BUSY");

    /** A key says whose it is and for which provider, and a topic whose words they are and which key must pay. */
    private static final Pattern KEY = Pattern.compile("made-up-(user\\d+|ours)-([a-z]+)-v\\d+");
    private static final Pattern TOPIC = Pattern.compile("(user\\d+) (own|ours) round");

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(PostgresContainer.IMAGE);
    private static final StubProvider STUB = new StubProvider();
    /** Calls made by each instance. */
    private static final Map<Integer, Integer> CALLS = new ConcurrentHashMap<>();

    private final List<String> wrong = new CopyOnWriteArrayList<>();
    private final Set<String> payers = ConcurrentHashMap.newKeySet();

    @TestConfiguration(proxyBeanMethods = false)
    static class Beans {

        @Bean
        @Primary
        ModelClient stubbedClient(SupportedModels models) {
            ModelClient real = new SpringAiModelClient(models, Beans::address);
            return (call, key) -> {
                CALLS.merge(System.identityHashCode(models), 1, Integer::sum);
                return real.call(call, key);
            };
        }

        @Bean
        @Primary
        ProviderKeyCheck stubbedCheck() {
            return new ProviderKeyCheck(Beans::address, Duration.ofSeconds(10));
        }

        @Bean
        @Primary
        FakeSafety fakeSafety() {
            return new FakeSafety();
        }

        /** Each provider under a path of its own, so that the stub knows who was meant. */
        private static String address(AiProvider provider) {
            return STUB.address() + "/" + provider.id();
        }
    }

    @Test
    void everyCallIsPaidForByItsOwnUserAndEveryPlanIsTheirs() throws Exception {
        STUB.replies(this::answer);
        try (ConfigurableApplicationContext one = start(); ConfigurableApplicationContext two = start()) {
            JdbcClient jdbc = one.getBean(JdbcClient.class);
            List<Future<?>> users = new ArrayList<>();
            try (ExecutorService threads = Executors.newFixedThreadPool(USERS)) {
                for (int i = 0; i < USERS; i++) {
                    String name = "user" + i;
                    UUID id = Jobs.user(jdbc, name);
                    long seed = i;
                    users.add(threads.submit(() -> {
                        beBusy(new Random(seed), name, id, one, two);
                        return null;
                    }));
                }
                for (Future<?> user : users) {
                    user.get(4, TimeUnit.MINUTES);
                }
            }
            assertThat(wrong).isEmpty();
            assertEverythingIsWithItsUser(jdbc);
        } finally {
            STUB.close();
        }
        assertThat(CALLS).as("both instances worked").hasSize(2);
        assertThat(payers).as("everybody's keys were used").hasSize(USERS + 1).contains("ours");
    }

    /** One user, who asks for one plan after another on either instance. */
    private static void beBusy(Random random, String name, UUID id, ConfigurableApplicationContext... instances)
            throws Exception {
        for (AiProvider provider : AiProvider.values()) {
            saveKey(any(random, instances), id, name, provider, 1);
        }
        for (int round = 0; round < ROUNDS; round++) {
            boolean own = random.nextInt(5) > 0;
            AiProvider provider = AiProvider.values()[(round + random.nextInt(2)) % AiProvider.values().length];
            JobService jobs = any(random, instances).getBean(JobService.class);
            PlanRequest request = new PlanRequest("Learn " + name + (own ? " own" : " ours") + " round " + round,
                    StartingLevel.BEGINNER, "en", PlanCost.FREE_ONLY, null);
            UUID job = jobs.submit(id, JobKind.GENERATE, GenerationInput.write(request), "round " + round,
                    own ? KeySource.OWN : KeySource.OURS, own ? provider.id() + "/made/up" : null).job().id();
            switch (random.nextInt(4)) {
                case 0 -> saveKey(any(random, instances), id, name, provider, round + 2);
                case 1 -> {
                    any(random, instances).getBean(OwnKeys.class).remove(id, provider);
                    Thread.sleep(random.nextInt(50));
                    saveKey(any(random, instances), id, name, provider, round + 2);
                }
                default -> {
                }
            }
            JobStore store = any(random, instances).getBean(JobStore.class);
            long end = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
            while (!store.find(job).orElseThrow().status().isFinished()) {
                assertThat(System.nanoTime()).as("job of " + name).isLessThan(end);
                Thread.sleep(100);
            }
        }
    }

    private static void saveKey(ConfigurableApplicationContext instance, UUID id, String name, AiProvider provider,
            int version) throws InterruptedException {
        try {
            instance.getBean(OwnKeys.class).save(id, provider, key(name, provider, version));
        } catch (ApiException ex) {
            // The stub accepts every key that is its user's.
            throw new AssertionError(ex.error().code());
        }
    }

    private static ProviderKey key(String name, AiProvider provider, int version) {
        return ProviderKey.of("made-up-" + name + "-" + provider.id() + "-v" + version);
    }

    private static ConfigurableApplicationContext any(Random random, ConfigurableApplicationContext... instances) {
        return instances[random.nextInt(instances.length)];
    }

    /** What every provider does. It notes whatever does not belong together. */
    private void answer(HttpExchange exchange) throws IOException {
        StubProvider.Received sent = StubProvider.current();
        String provider = sent.path().split("/")[1];
        Matcher key = KEY.matcher(sent.key());
        if (!key.matches() || !key.group(2).equals(provider)) {
            wrong.add("A key at the wrong provider: " + sent.key() + " at " + sent.path());
            StubProvider.json(400, "{}").send(exchange);
            return;
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        if (sent.method().equals("GET")) {
            StubProvider.json(200, "{}").send(exchange);
            return;
        }
        Set<String> owners = new TreeSet<>();
        Matcher topic = TOPIC.matcher(sent.body().toString());
        while (topic.find()) {
            owners.add(topic.group(2).equals("own") ? topic.group(1) : "ours");
        }
        if (!owners.equals(Set.of(key.group(1)))) {
            wrong.add("The key of " + key.group(1) + " paid for the words of " + owners);
        }
        payers.add(key.group(1));
        pause(random.nextInt(120));
        int luck = random.nextInt(100);
        if (luck < 10) {
            StubProvider.json(401, "{\"error\":\"made-up\"}").send(exchange);
        } else if (luck < 25) {
            StubProvider.json(500, "{\"error\":\"made-up\"}").send(exchange);
        } else if (luck < 35) {
            StubProvider.json(429, "{\"error\":\"made-up\"}").send(exchange);
        } else {
            topic.reset();
            topic.find();
            StubProvider.json(200, plan(AiProvider.of(provider), topic.group(1))).send(exchange);
        }
    }

    private static String plan(AiProvider provider, String user) {
        ObjectNode draft = Drafts.valid();
        for (int i = 0; i < draft.get("nodes").size(); i++) {
            Drafts.node(draft, i).put("title", "Step " + i + " for " + user);
        }
        return ProviderAnswers.answer(provider, draft.toString(), ProviderAnswers.complete(provider));
    }

    private static void pause(int millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static void assertEverythingIsWithItsUser(JdbcClient jdbc) {
        assertThat(jdbc.sql("SELECT count(*) FROM generation_jobs").query(Integer.class).single())
                .isEqualTo(USERS * ROUNDS);
        assertThat(jdbc.sql("SELECT DISTINCT error_code FROM generation_jobs WHERE status <> 'SUCCEEDED'")
                .query(String.class).list()).isSubsetOf(EXPECTED_FAILURES);
        // Each plan belongs to the user of its job, and so does every word in it.
        assertThat(jdbc.sql("""
                        SELECT count(*) FILTER (WHERE r.owner_id = u.id AND r.title LIKE 'Learn ' || u.username || ' %'
                                   AND n.title LIKE '% for ' || u.username) AS theirs,
                               count(*) AS all, count(DISTINCT j.id) AS jobs
                        FROM generation_jobs j JOIN users u ON u.id = j.user_id
                        JOIN roadmap_versions v ON v.id = j.result_version_id JOIN roadmaps r ON r.id = v.roadmap_id
                        JOIN nodes n ON n.version_id = v.id
                        """).query().singleRow()).satisfies(row -> {
                            assertThat(row.get("theirs")).isEqualTo(row.get("all"));
                            assertThat((Long) row.get("jobs")).isGreaterThan(USERS * ROUNDS / 2);
                        });
        assertThat(jdbc.sql("SELECT count(*) FROM generation_jobs WHERE status = 'SUCCEEDED'").query(Integer.class)
                .single()).as("no plan without its job")
                .isEqualTo(jdbc.sql("SELECT count(*) FROM roadmaps").query(Integer.class).single());
        assertThat(jdbc.sql("SELECT count(*) FROM ai_usage a JOIN generation_jobs j ON j.id = a.job_id "
                        + "WHERE a.user_id <> j.user_id OR a.key_source <> j.key_source OR a.outcome = 'RUNNING'")
                .query(Integer.class).single()).isZero();
        Jobs.assertCountersMatchJobs(jdbc);
    }

    private static ConfigurableApplicationContext start() {
        List<String> arguments = new ArrayList<>(List.of("--server.port=0", "--management.server.port=0",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword(),
                "--quest-engine.jobs.poll=20ms", "--quest-engine.jobs.workers=8",
                "--quest-engine.jobs.retry-delays=50ms,100ms",
                "--quest-engine.own-keys.providers=anthropic,openai,gemini,openrouter,groq",
                "--" + OwnKeySecrets.ONE_IS_SET,
                "--quest-engine.ai.model=anthropic/made/up"));
        for (AiProvider provider : AiProvider.values()) {
            String model = "--quest-engine.ai.models[" + provider.id() + "/made/up].";
            arguments.addAll(List.of("--" + provider.keyName() + "=made-up-ours-" + provider.id() + "-v1",
                    model + "plans-per-month=1000", model + "job-input-tokens=45000",
                    model + "job-output-tokens=24000", model + "input-price=1", model + "output-price=10"));
            if (provider == AiProvider.OPENROUTER) {
                arguments.add(model + "upstream=some-host");
            }
        }
        return SpringApplication.run(new Class<?>[] {QuestEngineApplication.class, Beans.class},
                arguments.toArray(String[]::new));
    }
}
