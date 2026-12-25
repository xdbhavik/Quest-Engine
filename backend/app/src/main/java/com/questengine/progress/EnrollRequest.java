package com.questengine.progress;

import com.questengine.blueprint.StartingLevel;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * @param versionId         the latest version the learner saw, which is the one enrolled in
 * @param confirmedNodeKeys the prerequisites the learner says they already know (decision C3)
 * @param dailyMinutes      null takes the account's daily budget
 * @param targetDate        null for none
 * @param freeOnly          null means paid resources are fine
 * @param language          the one language wanted for resources, null for any
 */
record EnrollRequest(
        @NotNull UUID versionId,
        @NotNull StartingLevel startingLevel,
        @NotNull List<@NotNull UUID> confirmedNodeKeys,
        @Min(1) @Max(1440) Integer dailyMinutes,
        LocalDate targetDate,
        Boolean freeOnly,
        @Size(max = 35) @Pattern(regexp = "[A-Za-z]{2,3}(-[A-Za-z0-9]{1,8})*") String language) {
}
