package com.questengine.identity;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** What other modules need to know about an account to plan for it. */
@Component
public class Learners {

    /**
     * @param dailyBudgetMinutes the account's minutes a day
     * @param today              the date it is now where the learner is
     */
    public record Learner(int dailyBudgetMinutes, LocalDate today) {
    }

    private final UserRepository users;
    private final Clock clock;

    Learners(UserRepository users, Clock clock) {
        this.users = users;
        this.clock = clock;
    }

    /**
     * Locks the user row until the caller's transaction ends. It is the first lock taken, before a roadmap or an
     * enrollment, so changes to one learner take turns.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Learner lock(UUID userId) {
        User user = users.lockById(userId)
                .orElseThrow(() -> new AuthenticationCredentialsNotFoundException("The account no longer exists"));
        return new Learner(user.dailyBudgetMinutes(), LocalDate.now(clock.withZone(ZoneId.of(user.timezone()))));
    }
}
