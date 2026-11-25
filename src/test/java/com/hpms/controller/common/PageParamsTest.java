package com.hpms.controller.common;

import com.hpms.exception.AppException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PageParamsTest {

    @Test
    @DisplayName("A page from 0 and a size from 1 to the maximum make a request")
    void acceptsAValidRange() {
        Pageable first = PageParams.validatedPageable(0, 1, 100);
        Pageable last = PageParams.validatedPageable(7, 100, 100);

        assertThat(first.getPageNumber()).isZero();
        assertThat(first.getPageSize()).isEqualTo(1);
        assertThat(last.getPageNumber()).isEqualTo(7);
        assertThat(last.getPageSize()).isEqualTo(100);
    }

    @Test
    @DisplayName("A negative page, a size of 0 and a size over the maximum are SYS_006")
    void refusesOutOfRange() {
        for (int[] bad : new int[][]{{-1, 20}, {0, 0}, {0, -5}, {0, 101}}) {
            assertThatThrownBy(() -> PageParams.validatedPageable(bad[0], bad[1], 100))
                    .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("SYS_006"));
        }
    }
}
