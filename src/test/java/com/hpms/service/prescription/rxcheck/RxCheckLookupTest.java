package com.hpms.service.prescription.rxcheck;

import com.hpms.enums.RxCheckLookupStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RxCheckLookupTest {

    private static final RxCheckInteractionResult INTERACTION =
            new RxCheckInteractionResult(true, "major", 4, "M", "S", "G", List.of());

    @Test
    @DisplayName("Factories give the matching status, and details only for a found interaction")
    void factories() {
        assertThat(RxCheckLookup.interactionFound(INTERACTION).isInteractionFound()).isTrue();
        assertThat(RxCheckLookup.interactionFound(INTERACTION).interaction()).isSameAs(INTERACTION);
        assertThat(RxCheckLookup.noInteraction().status()).isEqualTo(RxCheckLookupStatus.NO_INTERACTION);
        assertThat(RxCheckLookup.noInteraction().isUnavailable()).isFalse();
        assertThat(RxCheckLookup.unavailable().isUnavailable()).isTrue();
        assertThat(RxCheckLookup.unavailable().isInteractionFound()).isFalse();
    }

    @Test
    @DisplayName("Inconsistent lookups cannot be built: no status, details without a hit, a hit without details")
    void rejectsInconsistentState() {
        assertThatThrownBy(() -> new RxCheckLookup(null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RxCheckLookup(RxCheckLookupStatus.UNAVAILABLE, INTERACTION))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RxCheckLookup.interactionFound(null)).isInstanceOf(IllegalArgumentException.class);
    }
}
