package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Only links to the listed sites survive (task 2.4.7). */
class ResourceHostsTest {

    private final ResourceHosts hosts = new ResourceHosts(List.of("*.wikipedia.org", "docs.python.org"));

    @ParameterizedTest
    @ValueSource(strings = {"https://en.wikipedia.org/wiki/Chess", "https://en.m.wikipedia.org/wiki/Chess?a=b#c",
            "HTTPS://Docs.Python.ORG/3/", "https://docs.python.org", "https://docs.python.org/@evil.example/"})
    void aListedSiteIsAllowed(String url) {
        assertThat(hosts.allows(url)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://docs.python.org/3/",
            "https://wikipedia.org/wiki/Chess",
            "https://evilwikipedia.org/",
            "https://en.wikipedia.org.evil.example/",
            "https://en-wikipedia.org/",
            "https://python.org/",
            "https://www.docs.python.org/",
            "https://docs.python.org./3/",
            "https://docs.python.org:443/3/",
            "https://docs.python.org:8443/3/",
            "https://docs.python.org@evil.example/",
            "https://user@docs.python.org/",
            "https://user:pass@docs.python.org/",
            "https://evil.example/docs.python.org",
            "https://evil.example\\.wikipedia.org/",
            "https://evil.example#.wikipedia.org",
            "https://evil.example?.wikipedia.org",
            "https://evil.example%2F.wikipedia.org/",
            "https://.wikipedia.org/",
            "https://a..wikipedia.org/",
            "https://d\u043ecs.python.org/",
            "https://xn--dcs-gmc.python.org/",
            "https://[::1]/", "https://127.0.0.1/", "https:///docs.python.org/", "https:docs.python.org",
            "//docs.python.org/", "docs.python.org", "javascript:alert(1)//docs.python.org", "ftp://docs.python.org/",
            " https://docs.python.org/", "https://docs.python.org/a b", "https://docs.python.org/\n", ""})
    void anythingElseIsNot(String url) {
        assertThat(hosts.allows(url)).isFalse();
    }

    @Test
    void onlyTheLinksGoAndEverythingElseStays() {
        ObjectNode draft = Drafts.valid();
        Drafts.resource(draft, 1).put("url", "https://evil.example/");
        Drafts.resource(draft, 2).putNull("url");
        var plan = PlanReader.read(draft.toString()).plan();

        var filtered = hosts.filter(plan);

        assertThat(filtered.edges()).isEqualTo(plan.edges());
        assertThat(filtered.nodes().get(0)).isEqualTo(plan.nodes().get(0));
        assertThat(filtered.nodes().get(1).resources()).isEmpty();
        assertThat(filtered.nodes().get(1).checklist()).isEqualTo(plan.nodes().get(1).checklist());
        assertThat(filtered.nodes().get(2).resources()).isEmpty();
    }
}
