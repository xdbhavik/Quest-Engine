package com.questengine.gamification;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records awards of XP. Each thing is paid once for an enrollment, which the ledger's unique key decides. What it
 * returns is what the caller adds to the account's total and to the day, in the same transaction.
 */
@Component
public class XpLedger {

    /** The bonuses of project plan, section 9.1. */
    static final int TIER_BONUS = 50;
    static final int ROADMAP_BONUS = 200;

    private enum Reason {
        NODE, TIER, ROADMAP
    }

    private final JdbcClient jdbc;

    XpLedger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * The XP of a completed node.
     *
     * @return the amount recorded, or 0 if this node has already been paid for this enrollment
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int node(UUID userId, UUID enrollmentId, UUID nodeKey, int amount) {
        return award(userId, enrollmentId, nodeKey, Reason.NODE, nodeKey.toString(), amount);
    }

    /**
     * The bonus for the last node of a tier (decision C7).
     *
     * @param nodeKey the node whose completion finished the tier
     * @return the amount recorded, or 0 if this tier has already been paid for this enrollment
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int tier(UUID userId, UUID enrollmentId, UUID nodeKey, int tier) {
        return award(userId, enrollmentId, nodeKey, Reason.TIER, Integer.toString(tier), TIER_BONUS);
    }

    /**
     * The bonus for completing the roadmap.
     *
     * @param nodeKey the node whose completion finished it
     * @return the amount recorded, or 0 if the roadmap has already been paid for this enrollment
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int roadmap(UUID userId, UUID enrollmentId, UUID nodeKey, UUID roadmapId) {
        return award(userId, enrollmentId, nodeKey, Reason.ROADMAP, roadmapId.toString(), ROADMAP_BONUS);
    }

    private int award(UUID userId, UUID enrollmentId, UUID nodeKey, Reason reason, String awardKey, int amount) {
        return jdbc.sql("""
                INSERT INTO xp_ledger (user_id, enrollment_id, node_key, reason, award_key, amount)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (enrollment_id, reason, award_key) DO NOTHING
                RETURNING amount
                """)
                .params(userId, enrollmentId, nodeKey, reason.name(), awardKey, amount)
                .query(Integer.class)
                .optional()
                .orElse(0);
    }
}
