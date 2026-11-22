package com.hpms.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ParaclinicalStatusTest {

    @Test
    @DisplayName("An order with every line waiting, or without lines, should be waiting")
    void allWaiting() {
        assertThat(ParaclinicalStatus.ofOrder(List.of("PENDING", "PENDING"))).isEqualTo(ParaclinicalStatus.PENDING);
        assertThat(ParaclinicalStatus.ofOrder(List.of())).isEqualTo(ParaclinicalStatus.PENDING);
    }

    @Test
    @DisplayName("An order with at least one line started and not all finished should be in progress")
    void started() {
        assertThat(ParaclinicalStatus.ofOrder(List.of("PROCESSING", "PENDING"))).isEqualTo(ParaclinicalStatus.PROCESSING);
        assertThat(ParaclinicalStatus.ofOrder(List.of("COMPLETED", "PENDING"))).isEqualTo(ParaclinicalStatus.PROCESSING);
        assertThat(ParaclinicalStatus.ofOrder(List.of("COMPLETED", "PROCESSING"))).isEqualTo(ParaclinicalStatus.PROCESSING);
    }

    @Test
    @DisplayName("An order closes only when every line is finished")
    void closes() {
        assertThat(ParaclinicalStatus.ofOrder(List.of("COMPLETED", "COMPLETED"))).isEqualTo(ParaclinicalStatus.COMPLETED);
        assertThat(ParaclinicalStatus.ofOrder(List.of("COMPLETED"))).isEqualTo(ParaclinicalStatus.COMPLETED);
    }

    @Test
    @DisplayName("is() should match the stored name exactly")
    void is() {
        assertThat(ParaclinicalStatus.PENDING.is("PENDING")).isTrue();
        assertThat(ParaclinicalStatus.PENDING.is("pending")).isFalse();
        assertThat(ParaclinicalStatus.PENDING.is(null)).isFalse();
    }
}
