package com.questengine.identity;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDate;
import java.util.UUID;

/**
 * What a user sees about their own account. The password hash has no place here.
 *
 * @param cacheSharing whether the user chose to share generated plans. It is paused while the policy is not accepted.
 * @param policy the policy in force and whether the user has accepted it, left out while there is none
 */
record MeResponse(UUID id, String username, String email, Role role, String timezone, int dailyBudgetMinutes,
        Streak streak, Xp xp, boolean cacheSharing,
        @JsonInclude(JsonInclude.Include.NON_NULL) PolicyAcceptances.Status policy) {

    record Streak(int current, int longest, LocalDate lastActiveDate, int freezes) {
    }

    record Xp(long total, int level) {
    }

    static MeResponse of(User user, PolicyAcceptances.Status policy) {
        return new MeResponse(user.id(), user.username(), user.email(), user.role(), user.timezone(),
                user.dailyBudgetMinutes(), new Streak(user.currentStreak(), user.longestStreak(),
                        user.lastActiveDate(), user.streakFreezes()),
                new Xp(user.totalXp(), Level.of(user.totalXp())), user.sharesPlans(), policy);
    }
}
