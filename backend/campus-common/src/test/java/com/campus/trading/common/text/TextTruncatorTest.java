package com.campus.trading.common.text;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TextTruncatorTest {

    @Test
    void truncateDoesNotSplitEmojiSurrogatePairs() {
        String text = "ab😀cd";
        // 'a' (0), 'b' (1), high surrogate (2), low surrogate (3), 'c' (4), 'd' (5)
        assertThat(TextTruncator.truncate(text, 3)).isEqualTo("ab");
        assertThat(TextTruncator.truncate(text, 4)).isEqualTo("ab😀");
        assertThat(TextTruncator.truncate(text, 10)).isEqualTo(text);
        assertThat(TextTruncator.truncate(null, 5)).isNull();
    }

    @Test
    void truncateWithEllipsisRespectsMaxLengthAndSurrogates() {
        String text = "你好😀世界";
        assertThat(TextTruncator.truncateWithEllipsis(text, 3)).isEqualTo("你好...");
        assertThat(TextTruncator.truncateWithEllipsis("短文", 10)).isEqualTo("短文");
    }
}
