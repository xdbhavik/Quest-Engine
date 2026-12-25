package com.questengine.blueprint;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

/**
 * Every template that ships passes the gates, approved or not, so a bad one fails the build rather than startup. Also the
 * example in the format guide.
 */
class ShippedTemplatesTest {

    private static final TemplateRules RULES = TemplateSamples.rules();

    @Test
    void everyShippedTemplatePasses() {
        check("classpath:catalog/");
    }

    /** Guards the check above, which finds nothing while no template ships. */
    @Test
    void theCheckReadsEveryTemplateItIsGiven() {
        assertThat(check("classpath:catalog-fixtures/two-goals/")).isEqualTo(2);
    }

    @Test
    void theExampleInTheFormatGuidePasses() {
        TemplateRules.Checked checked =
                RULES.check(TemplateFile.parse(TemplateSamples.guideExample()), "sourdough-basics", 1);

        assertThat(checked.draft().nodes()).hasSize(2);
        assertThat(checked.placements()).hasSize(1);
    }

    /**
     * Each folder is named well, its versions have no gap or stray file, each passes the gates, any approval is of the
     * file as it is, and no two templates share a name.
     *
     * @return how many files were checked
     */
    private static int check(String location) {
        Map<String, String> names = new HashMap<>();
        int files = 0;
        for (TemplateSource.Folder folder : new TemplateSource(new DefaultResourceLoader()).discover(location)) {
            assertThat(folder.unknown()).as(folder.name()).isEmpty();
            int expected = 1;
            for (Map.Entry<Integer, TemplateSource.Version> version : folder.versions().entrySet()) {
                String path = folder.name() + "/v" + version.getKey() + ".json";
                assertThat(version.getKey()).as("no gap before " + path).isEqualTo(expected++);
                assertThat(version.getValue().template()).as(path).isNotNull();
                byte[] file = TemplateSource.read(version.getValue().template(), TemplateFile.MAX_BYTES);

                TemplateRules.Checked checked =
                        RULES.check(TemplateFile.parse(file), folder.name(), version.getKey());

                checked.names().forEach(name -> assertThat(names.merge(name.key(), folder.name(), (a, b) -> a))
                        .as(path + " shares the name " + name.name()).isEqualTo(folder.name()));
                if (version.getValue().approval() != null) {
                    TemplateApproval approval = TemplateApproval.parse(TemplateSource.read(
                            version.getValue().approval(), TemplateApproval.MAX_BYTES));
                    assertThat(approval.sha256()).as("the approval of " + path).isEqualTo(TemplateApproval.hash(file));
                }
                files++;
            }
        }
        return files;
    }
}
