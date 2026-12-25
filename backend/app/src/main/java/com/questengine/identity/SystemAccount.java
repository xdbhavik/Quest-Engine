package com.questengine.identity;

import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * The account that owns curated roadmaps (task 1.5.5). It has the role SYSTEM, which sign-in treats as no account at
 * all, so nobody can act as it. Its username and address are taken, so nobody can register them either.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SystemAccount implements ApplicationRunner {

    public static final UUID ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    static final String USERNAME = "quest-engine";
    static final String EMAIL = "system@quest-engine.invalid";

    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;

    SystemAccount(JdbcClient jdbc, PasswordEncoder passwords) {
        this.jdbc = jdbc;
        this.passwords = passwords;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        ensure();
    }

    /**
     * Creates the account if it is missing. Safe on several instances at once.
     *
     * @throws IllegalStateException if another account holds its username or email
     */
    public void ensure() {
        if (exists()) {
            return;
        }
        // Nobody is told this password. No conflict target, so that a second instance inserting at once waits and then
        // does nothing, whichever unique key it meets first.
        jdbc.sql("INSERT INTO users (id, email, username, password_hash, timezone, daily_budget_minutes, role) "
                + "VALUES (?, ?, ?, ?, 'UTC', 60, ?) ON CONFLICT DO NOTHING")
                .params(ID, EMAIL, USERNAME, passwords.encode(UUID.randomUUID().toString()), Role.SYSTEM.name())
                .update();
        if (!exists()) {
            throw new IllegalStateException("The system account cannot be created: another account holds the username "
                    + USERNAME + " or the email " + EMAIL + ".");
        }
    }

    private boolean exists() {
        return jdbc.sql("SELECT count(*) FROM users WHERE id = ?").param(ID).query(Integer.class).single() == 1;
    }
}
