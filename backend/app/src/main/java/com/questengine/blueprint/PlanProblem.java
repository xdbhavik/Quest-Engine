package com.questengine.blueprint;

import java.util.List;

/**
 * One thing wrong with a generated plan, told so that the model can avoid it next time. It is stored with the job, so
 * it never repeats a text of the plan.
 *
 * @param at    where it is, such as {@code nodes[2].title}, counting from 0. Empty for the plan as a whole
 * @param limit the limit that was passed, or null
 */
public record PlanProblem(String code, List<String> at, Integer limit) {

    public PlanProblem {
        at = List.copyOf(at);
    }

    public PlanProblem(String code, String at) {
        this(code, List.of(at), null);
    }

    public PlanProblem(String code, String at, int limit) {
        this(code, List.of(at), limit);
    }
}
