package com.questengine.blueprint;

import static com.questengine.blueprint.TemplateSamples.bytes;
import static com.questengine.blueprint.TemplateSamples.map;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TemplateApprovalTest {

    private static final String HASH = "0123456789abcdef".repeat(4);

    @Test
    void readsAnApproval() {
        TemplateApproval approval = TemplateApproval.parse(bytes(fields()));

        assertThat(approval).isEqualTo(new TemplateApproval(HASH, "reviewer", LocalDate.of(2026, 1, 2),
                LocalDate.of(2026, 1, 1)));
    }

    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
            "sha256, -, sha256",
            "sha256, abc, sha256",
            "approvedBy, -, approvedBy",
            "approvedBy, '  ', approvedBy",
            "approvedOn, -, approvedOn",
            "approvedOn, 2026-02-30, approvedOn",
            "approvedOn, 01/02/2026, approvedOn",
            "approvedOn, +999999999-01-01, approvedOn",
            "linksCheckedOn, -, linksCheckedOn",
            "linksCheckedOn, yesterday, linksCheckedOn",
    })
    void everyValueIsChecked(String field, String value, String named) {
        Map<String, Object> fields = fields();
        fields.put(field, value);

        assertThatThrownBy(() -> TemplateApproval.parse(bytes(fields)))
                .isInstanceOf(TemplateException.class).hasMessageContaining(named);
    }

    @Test
    void unknownFieldsAndLongNamesAndLargeFilesAreRefused() {
        Map<String, Object> extra = fields();
        extra.put("note", "x");
        assertThatThrownBy(() -> TemplateApproval.parse(bytes(extra))).hasMessageContaining("note");

        Map<String, Object> name = fields();
        name.put("approvedBy", "a".repeat(81));
        assertThatThrownBy(() -> TemplateApproval.parse(bytes(name))).hasMessageContaining("approvedBy");

        assertThatThrownBy(() -> TemplateApproval.parse(" ".repeat(4097).getBytes(StandardCharsets.UTF_8)))
                .hasMessageContaining("larger than 4096 bytes");
    }

    @Test
    void theHashIgnoresOnlyCarriageReturns() {
        String unix = "{\"a\":1}\n";

        assertThat(hash(unix)).isEqualTo("e346432021b04179518d9614f3560ccd71354a4ee101ddcb893d6959a9d6301c")
                .isEqualTo(hash("{\"a\":1}\r\n"));
        assertThat(hash("{\"a\":2}\n")).isNotEqualTo(hash(unix));
        assertThat(hash("{\"a\": 1}\n")).isNotEqualTo(hash(unix));
    }

    private static String hash(String text) {
        return TemplateApproval.hash(text.getBytes(StandardCharsets.UTF_8));
    }

    private static Map<String, Object> fields() {
        return map("sha256", HASH, "approvedBy", "reviewer", "approvedOn", "2026-01-02",
                "linksCheckedOn", "2026-01-01");
    }
}
