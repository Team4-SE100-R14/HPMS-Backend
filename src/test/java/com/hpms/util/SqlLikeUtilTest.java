package com.hpms.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SqlLikeUtilTest {

    @Test
    @DisplayName("Wildcards and the escape character should be made literal")
    void escapesSpecialCharacters() {
        assertThat(SqlLikeUtil.escape("100%_done!", '!')).isEqualTo("100!%!_done!!");
    }

    @Test
    @DisplayName("Plain text should be left alone")
    void leavesPlainTextAlone() {
        assertThat(SqlLikeUtil.escape("nguyen van a", '!')).isEqualTo("nguyen van a");
    }

    @Test
    @DisplayName("containsPattern should wrap the escaped text in wildcards")
    void containsPattern() {
        assertThat(SqlLikeUtil.containsPattern("a_b", '!')).isEqualTo("%a!_b%");
        assertThat(SqlLikeUtil.containsPattern("%", '!')).isEqualTo("%!%%");
    }
}
