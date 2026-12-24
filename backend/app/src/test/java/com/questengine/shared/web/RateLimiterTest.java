package com.questengine.shared.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RateLimiterTest {

    @ParameterizedTest
    @CsvSource({
            "203.0.113.9, 203.0.113.9",
            "'2001:db8:1:2:3:4:5:6', 20010db800010002/64",
            "'2001:db8:1:2::ffff', 20010db800010002/64",
            "'2001:DB8:1:3::1', 20010db800010003/64",
            "'::ffff:203.0.113.9', 203.0.113.9",
            "not:an:address, not:an:address",
            "example.com, example.com",
    })
    void addressesAreGroupedByTheBlockAClientHolds(String address, String key) {
        assertThat(RateLimiter.addressKey(address)).isEqualTo(key);
    }

    @ParameterizedTest
    @CsvSource({"x", "f:"})
    void aVeryLongAddressStillFitsTheBucketColumn(String start) {
        assertThat(RateLimiter.addressKey(start + "0".repeat(500))).hasSizeLessThanOrEqualTo(64);
    }
}
