package com.questengine.progress;

import static org.assertj.core.api.Assertions.assertThat;

import com.questengine.blueprint.ResourceCost;
import com.questengine.blueprint.ResourceKind;
import com.questengine.blueprint.ResourceLevel;
import com.questengine.blueprint.StartingLevel;
import com.questengine.blueprint.VersionView;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ResourceSelectionTest {

    @Test
    void aNodeWithoutResourcesSaysSo() {
        ResourceSelection.Choice choice = ResourceSelection.select(List.of(), true, "en", StartingLevel.BEGINNER);

        assertThat(choice.fit()).isEqualTo(ResourceFit.NONE_LISTED);
        assertThat(choice.resources()).isEmpty();
    }

    @Test
    void costAndLanguageAreHardLimits() {
        var paid = resource("paid", ResourceCost.PAID, "en", ResourceLevel.BEGINNER);
        var french = resource("french", ResourceCost.FREE, "fr", ResourceLevel.BEGINNER);
        var fine = resource("fine", ResourceCost.FREE, "en", ResourceLevel.ADVANCED);

        var choice = ResourceSelection.select(List.of(paid, french, fine), true, "en", StartingLevel.BEGINNER);

        assertThat(choice.fit()).isEqualTo(ResourceFit.FITS);
        assertThat(choice.resources()).containsExactly(fine);
        var none = ResourceSelection.select(List.of(paid, french), true, "en", StartingLevel.BEGINNER);
        assertThat(none.fit()).isEqualTo(ResourceFit.NONE_FIT);
        assertThat(none.resources()).isEmpty();
    }

    @Test
    void withoutLimitsEverythingFits() {
        var paid = resource("paid", ResourceCost.PAID, "fr", null);

        assertThat(ResourceSelection.select(List.of(paid), false, null, StartingLevel.BEGINNER).resources())
                .containsExactly(paid);
    }

    @ParameterizedTest
    @CsvSource({
        "en, en-GB, FITS",
        "EN, en, FITS",
        "en-gb, en-GB, FITS",
        "en-GB, en, NONE_FIT",
        "en, eng, NONE_FIT"})
    void aLanguageTakesItsRegions(String wanted, String offered, ResourceFit fit) {
        var one = resource("one", ResourceCost.FREE, offered, null);

        assertThat(ResourceSelection.select(List.of(one), false, wanted, StartingLevel.BEGINNER).fit())
                .isEqualTo(fit);
    }

    @Test
    void levelOnlyOrdersAndTiesKeepTheirOrder() {
        var advanced = resource("advanced", ResourceCost.FREE, "en", ResourceLevel.ADVANCED);
        var intermediate = resource("intermediate", ResourceCost.FREE, "en", ResourceLevel.INTERMEDIATE);
        var unlabelled = resource("unlabelled", ResourceCost.FREE, "en", null);
        var first = resource("first", ResourceCost.FREE, "en", ResourceLevel.BEGINNER);
        var second = resource("second", ResourceCost.FREE, "en", ResourceLevel.BEGINNER);

        var choice = ResourceSelection.select(List.of(advanced, intermediate, unlabelled, first, second), false, null,
                StartingLevel.BEGINNER);

        assertThat(choice.resources()).containsExactly(first, second, unlabelled, intermediate, advanced);
    }

    private static VersionView.ResourceView resource(String name, ResourceCost cost, String language,
            ResourceLevel level) {
        return new VersionView.ResourceView(ResourceKind.DOC, "https://example.com/" + name, name, cost, language,
                level);
    }
}
