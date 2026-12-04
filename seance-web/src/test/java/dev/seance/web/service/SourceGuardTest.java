package dev.seance.web.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.seance.web.api.SourceTooLargeException;
import org.junit.jupiter.api.Test;

class SourceGuardTest {

    @Test
    void exactlyTheLimitIsAccepted() {
        assertThatCode(() -> SourceGuard.check("A".repeat(51_200))).doesNotThrowAnyException();
    }

    @Test
    void oneByteOverIsRejectedWithLimitAndSize() {
        assertThatThrownBy(() -> SourceGuard.check("A".repeat(51_201)))
                .isInstanceOf(SourceTooLargeException.class)
                .hasMessage("Source is 51,201 bytes; the limit is 50 KB (51,200 bytes)");
    }

    @Test
    void multiByteCharactersCountAsBytes() {
        // "é" is 2 bytes in UTF-8: 25,600 of them fit, one more does not.
        assertThatCode(() -> SourceGuard.check("\u00e9".repeat(25_600))).doesNotThrowAnyException();
        assertThatThrownBy(() -> SourceGuard.check("\u00e9".repeat(25_600) + "A"))
                .isInstanceOf(SourceTooLargeException.class)
                .satisfies(e -> assertThat(((SourceTooLargeException) e).bytes()).isEqualTo(51_201));
        // A character outside the BMP is 4 bytes.
        assertThat(SourceGuard.utf8Length("\uD83D\uDD6F")).isEqualTo(4);
    }

    @Test
    void sourceLogShowsHashAndLengthOnly() {
        String described = SourceLog.describe("SECRET-PROGRAM");
        assertThat(described).matches("sha256=[0-9a-f]{12} bytes=14").doesNotContain("SECRET");
    }
}
