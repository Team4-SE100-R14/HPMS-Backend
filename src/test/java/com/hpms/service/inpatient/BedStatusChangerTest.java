package com.hpms.service.inpatient;

import com.hpms.constant.InpatientConstants;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.inpatient.Bed;
import com.hpms.entity.inpatient.BedStatusHistory;
import com.hpms.enums.BedStatus;
import com.hpms.repository.inpatient.BedStatusHistoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class BedStatusChangerTest {

    private static final Instant NOW = Instant.parse("2026-12-08T00:00:00Z");

    private BedStatusHistoryRepository historyRepository;
    private BedStatusChanger changer;
    private Bed bed;
    private MedicalStaff staff;

    @BeforeEach
    void setUp() {
        historyRepository = mock(BedStatusHistoryRepository.class);
        changer = new BedStatusChanger(historyRepository);
        bed = Bed.builder()
                .bedId("Bed-302A")
                .roomNumber("302")
                .department(Department.builder().departmentCode("DEP_INPATIENT").build())
                .bedStatus(BedStatus.AVAILABLE.name())
                .build();
        staff = MedicalStaff.builder().staffId("NV-26-0001").build();
    }

    @Test
    @DisplayName("Valid lifecycle transitions AVAILABLE -> OCCUPIED -> MAINTENANCE -> AVAILABLE record history")
    void allowsValidLifecycle() {
        changer.change(bed, BedStatus.OCCUPIED, NOW, staff, "Assign");
        changer.change(bed, BedStatus.MAINTENANCE, NOW.plusSeconds(60), staff, "Discharge");
        changer.change(bed, BedStatus.AVAILABLE, NOW.plusSeconds(120), staff, "Ready");

        assertThat(bed.getBedStatus()).isEqualTo(BedStatus.AVAILABLE.name());
        ArgumentCaptor<BedStatusHistory> saved = ArgumentCaptor.forClass(BedStatusHistory.class);
        verify(historyRepository, org.mockito.Mockito.times(3)).save(saved.capture());
        assertThat(saved.getAllValues())
                .allSatisfy(entry -> assertThat(entry.getBedStatusHistoryId())
                        .startsWith(InpatientConstants.BED_STATUS_HISTORY_ID_PREFIX));
    }

    @Test
    @DisplayName("Forbidden transitions (e.g. unused AVAILABLE -> MAINTENANCE) throw and write no history")
    void rejectsInvalidTransitions() {
        assertInvalid(BedStatus.AVAILABLE, BedStatus.MAINTENANCE);
        assertInvalid(BedStatus.AVAILABLE, BedStatus.AVAILABLE);
        assertInvalid(BedStatus.OCCUPIED, BedStatus.AVAILABLE);
        assertInvalid(BedStatus.OCCUPIED, BedStatus.OCCUPIED);
        assertInvalid(BedStatus.MAINTENANCE, BedStatus.OCCUPIED);
        assertInvalid(BedStatus.MAINTENANCE, BedStatus.MAINTENANCE);
        assertInvalid(BedStatus.AVAILABLE, null);

        verify(historyRepository, never()).save(any());
    }

    private void assertInvalid(BedStatus from, BedStatus to) {
        bed.setBedStatus(from.name());
        assertThatThrownBy(() -> changer.change(bed, to, NOW, staff, "Invalid"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(bed.getBedStatus()).isEqualTo(from.name());
    }
}
