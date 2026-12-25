package com.questengine.identity;

import java.time.LocalDate;
import java.util.UUID;

/** What a user sees about their own account. The password hash has no place here. */
record MeResponse(UUID id, String username, String email, Role role, String timezone, int dailyBudgetMinutes,
        Streak streak, Xp xp) {

    record Streak(int current, int longest, LocalDate lastActiveDate, int freezes) {
    }

    record Xp(long total, int level) {
    }

    static MeResponse of(User user) {
        return new MeResponse(user.id(), user.username(), user.email(), user.role(), user.timezone(),
                user.dailyBudgetMinutes(), new Streak(user.currentStreak(), user.longestStreak(),
                        user.lastActiveDate(), user.streakFreezes()),
                new Xp(user.totalXp(), Level.of(user.totalXp())));
    }
}
