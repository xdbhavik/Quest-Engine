package com.questengine.planning;

import java.time.Instant;

/**
 * A user's allowance of generated plans for this month. {@code reserved} are being made and {@code used} are done.
 * Nothing remains, rather than less than nothing, if the limit was lowered meanwhile.
 */
record AllowanceResponse(int limit, int used, int reserved, int remaining, Instant resetsAt) {

    static AllowanceResponse of(Allowances.Balance balance, int limit) {
        return new AllowanceResponse(limit, balance.used(), balance.reserved(),
                Math.max(0, limit - balance.used() - balance.reserved()), balance.resetsAt());
    }
}
