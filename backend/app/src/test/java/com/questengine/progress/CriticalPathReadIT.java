package com.questengine.progress;

import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.ApiClient;
import java.util.List;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;

/** The critical path of GET /api/enrollments/{id}. */
class CriticalPathReadIT extends ProgressApiTest {

    /** a leads to b and c, which both lead to d; b is the longer branch until most of it is ticked off. */
    private Quest branches(ApiClient client) throws Exception {
        return quest(client, List.of(step("a"), new Step("b", 90, false, List.of(75)), new Step("c", 60, false),
                goal("d")), "a>b", "a>c", "b>d", "c>d");
    }

    private List<String> path(Quest quest) throws Exception {
        return StreamSupport.stream(read(quest.client(), quest.id()).get("criticalPath").spliterator(), false)
                .map(key -> quest.keys().entrySet().stream()
                        .filter(entry -> entry.getValue().equals(key.asText()))
                        .findFirst().orElseThrow().getKey())
                .toList();
    }

    @Test
    void itFollowsTheMostMinutesLeftAndLeavesOutWhatIsFinished() throws Exception {
        Quest quest = branches(signIn("ann"));
        assertThat(path(quest)).containsExactly("a", "b", "d");

        quest.done("start", "a");
        quest.done("complete", "a");
        assertThat(path(quest)).containsExactly("b", "d");

        // 15 of b's 90 minutes are left, so c is now the longer branch.
        quest.done("start", "b");
        String item = "/api/enrollments/" + quest.id() + "/checklist/" + quest.keys().get("b1");
        assertThat(quest.client().put(item, java.util.Map.of("done", true)).statusCode()).isEqualTo(200);
        assertThat(path(quest)).containsExactly("c", "d");
    }

    @Test
    void itIsEmptyOnceNoWorkIsLeft() throws Exception {
        Quest quest = quest(signIn("ann"), List.of(step("a"), goal("b")), "a>b");
        for (String node : List.of("a", "b")) {
            quest.done("start", node);
            quest.done("complete", node);
        }

        assertThat(path(quest)).isEmpty();
    }
}
