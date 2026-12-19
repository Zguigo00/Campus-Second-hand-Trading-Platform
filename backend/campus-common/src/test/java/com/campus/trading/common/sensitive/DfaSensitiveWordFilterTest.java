package com.campus.trading.common.sensitive;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DfaSensitiveWordFilterTest {

    private final DfaSensitiveWordFilter filter = new DfaSensitiveWordFilter(List.of("刷单", "代考", "赌博"));

    @Test
    void detectsExactAndObfuscatedSensitiveWords() {
        assertThat(filter.containsSensitiveWord("诚招校园刷单兼职日结")).isTrue();
        assertThat(filter.containsSensitiveWord("高薪 刷*单 兼职")).isTrue();
        assertThat(filter.containsSensitiveWord("期末代\u200B考保过")).isTrue();
        assertThat(filter.mask("不要参加刷单和代考")).isEqualTo("不要参加**和**");
    }

    @Test
    void allowsNormalCampusListingText() {
        String clean = "九成新高等数学同济第七版教材，图书馆南门自提，35元";
        assertThat(filter.containsSensitiveWord(clean)).isFalse();
        assertThat(filter.mask(clean)).isEqualTo(clean);
    }
}
