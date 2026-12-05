package com.hpms.mapper;

import com.hpms.dto.response.inpatient.InpatientQueueItemResponse;
import com.hpms.repository.inpatient.InpatientQueueRow;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class InpatientMapperTest {

    private static final Instant NOW = Instant.parse("2026-12-05T08:00:00Z");

    private static InpatientQueueRow rowAdmittedAt(Instant indicatedAt) {
        return new InpatientQueueRow("BA-26-0001", "BN-26-0901", "Nguyễn Văn An", "DEP_INPATIENT",
                "Khoa Nội tổng hợp", "Viêm phổi cộng đồng", null, "NV-26-0005", "BS. Lê Thu Hà", indicatedAt);
    }

    @Test
    @DisplayName("A queue row keeps what the nurse needs and counts the whole minutes waited")
    void queueItemCountsWholeMinutes() {
        InpatientQueueItemResponse item = InpatientMapper.toQueueItem(rowAdmittedAt(NOW.minusSeconds(89 * 60 + 59)), NOW);

        assertThat(item.inpatientId()).isEqualTo("BA-26-0001");
        assertThat(item.patientId()).isEqualTo("BN-26-0901");
        assertThat(item.departmentName()).isEqualTo("Khoa Nội tổng hợp");
        assertThat(item.attendingDoctor().fullName()).isEqualTo("BS. Lê Thu Hà");
        assertThat(item.waitingMinutes()).isEqualTo(89);
    }

    @Test
    @DisplayName("A record with no ICD-10 code keeps it empty, and one admitted just now has waited no minutes")
    void queueItemWithoutCodeAndJustAdmitted() {
        InpatientQueueItemResponse item = InpatientMapper.toQueueItem(rowAdmittedAt(NOW), NOW);

        assertThat(item.icd10Code()).isNull();
        assertThat(item.waitingMinutes()).isZero();
    }

    @Test
    @DisplayName("An admission time a little ahead of the server clock never shows a negative wait")
    void waitIsNeverNegative() {
        assertThat(InpatientMapper.toQueueItem(rowAdmittedAt(NOW.plusSeconds(300)), NOW).waitingMinutes()).isZero();
    }
}
