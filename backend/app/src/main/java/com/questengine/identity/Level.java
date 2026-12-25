package com.questengine.identity;

import java.math.BigInteger;

/** The level an XP total stands for (project plan, section 9.1). It is worked out on read and never stored. */
final class Level {

    private Level() {
    }

    /**
     * @param totalXp the account's XP, not negative
     * @return {@code floor(sqrt(totalXp / 100)) + 1}, in whole numbers so that no boundary rounds the wrong way
     */
    static int of(long totalXp) {
        return BigInteger.valueOf(totalXp / 100).sqrt().intValueExact() + 1;
    }
}
