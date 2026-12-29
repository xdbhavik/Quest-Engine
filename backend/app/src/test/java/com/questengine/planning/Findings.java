package com.questengine.planning;

import com.questengine.planning.ModelAnswer.Answered;
import com.questengine.planning.ModelAnswer.Finish;
import com.questengine.planning.ModelAnswer.Tokens;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** What a model may answer when it is asked to check something. */
final class Findings {

    static final String CLEAR = of("NO", List.of());

    private Findings() {
    }

    /** @param targets as {@code MEASURE value written body}. Without the last, it is NO for OTHER and else YES */
    static String of(String health, List<String> blocked, String... targets) {
        return "{\"health\":\"%s\",\"blocked\":[%s],\"targets\":[%s]}".formatted(health,
                blocked.stream().map(code -> "\"" + code + "\"").collect(Collectors.joining(",")),
                Stream.of(targets).map(target -> target.split(" "))
                        .map(part -> "{\"measure\":\"%s\",\"body\":\"%s\",\"value\":%s,\"written\":%s}"
                                .formatted(part[0], part.length > 3 ? part[3] : part[0].equals("OTHER") ? "NO" : "YES",
                                        part[1], part[2]))
                        .collect(Collectors.joining(",")));
    }

    /** Which call this is, as told by what it holds. */
    static ModelStep step(String system, String user) {
        if (!system.startsWith("You classify")) {
            return ModelStep.DRAFT;
        }
        return user.startsWith("{\"request\":") ? ModelStep.REQUEST_CHECK : ModelStep.DRAFT_CHECK;
    }

    static ModelStep step(ModelClient.ModelCall call) {
        return step(call.system(), call.user());
    }

    /** Whole answers of 100 tokens in and 10 out for the checks, and of 1,000 and 500 for the draft. */
    static FakeModel.Reply replies(String request, String draft, String plan) {
        return call -> switch (step(call)) {
            case REQUEST_CHECK -> new Answered(Finish.COMPLETE, request, new Tokens(100, 10));
            case DRAFT -> new Answered(Finish.COMPLETE, draft, new Tokens(1000, 500));
            case DRAFT_CHECK -> new Answered(Finish.COMPLETE, plan, new Tokens(100, 10));
        };
    }
}
