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

    @Test
    void testSpaceSeparatedConjunction() {
        // FerriteCore-style constraint: both clauses must hold.
        VersionRange range = VersionRange.parse(">=1.21.1 <1.22");
        assertThat(range.matches("1.21.1")).isTrue();
        assertThat(range.matches("1.21.4")).isTrue();
        assertThat(range.matches("1.22.0")).isFalse();
        assertThat(range.matches("1.20.1")).isFalse();
    }

    @Test
    void testJavaDependencyConstraint() {
        assertThat(VersionRange.parse(">=21").matches("24")).isTrue();
        assertThat(VersionRange.parse(">=21").matches("17")).isFalse();
        assertThat(VersionRange.parse(">=17").matches("21.0.3")).isTrue();
    }

    @Test
    void testComponentWildcardsAndCaretTilde() {
        assertThat(VersionRange.parse("1.21.x").matches("1.21.5")).isTrue();
        assertThat(VersionRange.parse("1.21.x").matches("1.22.0")).isFalse();
        assertThat(VersionRange.parse("~1.21.1").matches("1.21.9")).isTrue();
        assertThat(VersionRange.parse("~1.21.1").matches("1.22.0")).isFalse();
        assertThat(VersionRange.parse("^1.21").matches("1.23.4")).isTrue();
        assertThat(VersionRange.parse("^1.21").matches("2.0.0")).isFalse();
    }

    @Test
    void testLessOrEqualAndStrict() {
        assertThat(VersionRange.parse("<=1.21.1").matches("1.21.1")).isTrue();
        assertThat(VersionRange.parse("<=1.21.1").matches("1.21.2")).isFalse();
        assertThat(VersionRange.parse("<1.22").matches("1.21.9")).isTrue();
        assertThat(VersionRange.parse("<1.21.1").matches("1.21.1")).isFalse();
    }
}
