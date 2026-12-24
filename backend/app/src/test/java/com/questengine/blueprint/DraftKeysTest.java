package com.questengine.blueprint;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.questengine.shared.error.ApiException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

class DraftKeysTest {

    private static final UUID NODE = UUID.fromString("0a000000-0000-0000-0000-00000000000a");
    private static final UUID OTHER_NODE = UUID.fromString("0b000000-0000-0000-0000-00000000000b");
    private static final UUID ITEM = UUID.fromString("0c000000-0000-0000-0000-00000000000c");

    private final DraftKeys keys = new DraftKeys(Map.of(NODE, Set.of(ITEM), OTHER_NODE, Set.of()));

    @Test
    void newNodesGetKeysAndOldNodesKeepTheirs() {
        List<DraftRequest.NodeInput> nodes =
                List.of(node("new:a"), node(NODE.toString(), ITEM.toString(), null), node("new:b", (String) null));

        assertThatCode(() -> keys.check(nodes)).doesNotThrowAnyException();
        Map<String, UUID> assigned = DraftKeys.assign(nodes);

        assertThat(assigned).containsOnlyKeys("new:a", NODE.toString(), "new:b");
        assertThat(assigned.get(NODE.toString())).isEqualTo(NODE);
        assertThat(assigned.get("new:a")).isNotEqualTo(assigned.get("new:b")).isNotIn(NODE, OTHER_NODE);
    }

    @Test
    void eachSaveMakesFreshKeys() {
        List<DraftRequest.NodeInput> nodes = List.of(node("new:a"));

        assertThat(DraftKeys.assign(nodes).get("new:a")).isNotEqualTo(DraftKeys.assign(nodes).get("new:a"));
    }

    /** The graph core then refuses the draft, naming the label the client used. */
    @Test
    void aRepeatedLabelStaysOneKey() {
        List<DraftRequest.NodeInput> nodes = List.of(node("new:a"), node("new:a"));

        assertThatCode(() -> keys.check(nodes)).doesNotThrowAnyException();
        assertThat(DraftKeys.assign(nodes)).containsOnlyKeys("new:a");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "0d000000-0000-0000-0000-00000000000d",
            "0A000000-0000-0000-0000-00000000000A",
            "a",
            "new:",
            "NEW:a",
            "",
    })
    void aKeyThatIsNeitherNewNorFromTheBaseIsRefused(String key) {
        assertThat(refusedFields(List.of(node(key)))).containsExactly("nodes[0].key");
    }

    @Test
    void aChecklistKeyMustComeFromTheSameNode() {
        String invented = UUID.randomUUID().toString();

        assertThat(refusedFields(List.of(node(NODE.toString(), invented))))
                .containsExactly("nodes[0].checklist[0].key");
        // Moved from another node, and put on a new node.
        assertThat(refusedFields(List.of(node(OTHER_NODE.toString(), ITEM.toString()),
                node("new:a", ITEM.toString()))))
                .containsExactly("nodes[0].checklist[0].key", "nodes[1].checklist[0].key");
        assertThat(refusedFields(List.of(node(NODE.toString(), "")))).containsExactly("nodes[0].checklist[0].key");
    }

    @Test
    void aChecklistKeyCannotBeUsedTwice() {
        assertThat(refusedFields(List.of(node(NODE.toString(), ITEM.toString(), ITEM.toString()))))
                .containsExactly("nodes[0].checklist[1].key");
    }

    @Test
    void inventedAndMovedKeysGetTheSameAnswer() {
        ApiException invented = refusal(List.of(node(OTHER_NODE.toString(), UUID.randomUUID().toString())));
        ApiException moved = refusal(List.of(node(OTHER_NODE.toString(), ITEM.toString())));

        assertThat(moved.error()).isEqualTo(invented.error());
    }

    @Test
    void theAnswerIsBounded() {
        List<DraftRequest.NodeInput> nodes = IntStream.range(0, 150).mapToObj(i -> node("x" + i)).toList();

        assertThat(refusedFields(nodes)).hasSize(100);
    }

    private ApiException refusal(List<DraftRequest.NodeInput> nodes) {
        ApiException refusal = catchThrowableOfType(ApiException.class, () -> keys.check(nodes));
        assertThat(refusal).isNotNull();
        assertThat(refusal.status()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(refusal.error().code()).isEqualTo("VALIDATION_FAILED");
        return refusal;
    }

    private List<String> refusedFields(List<DraftRequest.NodeInput> nodes) {
        List<?> fields = (List<?>) refusal(nodes).error().details().get("fields");
        return fields.stream().map(field -> String.valueOf(((Map<?, ?>) field).get("field"))).toList();
    }

    private static DraftRequest.NodeInput node(String key, String... checklistKeys) {
        return new DraftRequest.NodeInput(key, "t", null, 1, 5, true, null, null,
                Arrays.stream(checklistKeys).map(item -> new DraftRequest.ChecklistInput(item, "l", 5)).toList(),
                List.of());
    }
}
