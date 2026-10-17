package org.trinityloader.common.version;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

public class VersionRangeTest {
    @Test
    void testWildcardRange() {
        VersionRange range = VersionRange.parse("*");
        assertThat(range.matches("1.21.1")).isTrue();
    }

    @Test
    void testExactRange() {
        VersionRange range = VersionRange.parse("1.21.1");
        assertThat(range.matches("1.21.1")).isTrue();
        assertThat(range.matches("1.20.1")).isFalse();
    }

    @Test
    void testGreaterOrEqual() {
        VersionRange range = VersionRange.parse(">=1.21.0");
        assertThat(range.matches("1.21.1")).isTrue();
        assertThat(range.matches("1.20.4")).isFalse();
    }

    @Test
    void testNullAndEmpty() {
        VersionRange rangeNull = VersionRange.parse(null);
        assertThat(rangeNull.matches("1.21.1")).isTrue();

        VersionRange rangeEmpty = VersionRange.parse("");
        assertThat(rangeEmpty.matches("1.21.1")).isTrue();

        VersionRange exact = VersionRange.parse("1.21.1");
        assertThat(exact.matches(null)).isFalse();

        VersionRange ge = VersionRange.parse(">=1.21.0");
        assertThat(ge.matches(null)).isFalse();
    }
}
