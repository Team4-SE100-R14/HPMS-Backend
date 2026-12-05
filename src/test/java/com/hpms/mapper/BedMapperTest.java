package com.hpms.mapper;

import com.hpms.dto.response.inpatient.BedCardResponse;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.dto.response.inpatient.BedFilterResponse;
import com.hpms.entity.auth.Department;
import com.hpms.enums.BedCardStatus;
import com.hpms.enums.BedStatus;
import com.hpms.repository.inpatient.BedReadingRow;
import com.hpms.repository.inpatient.BedRoomRow;
import com.hpms.repository.inpatient.BedRow;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The card of a bed: its label, the six readings in a fixed order and the days in hospital. */
class BedMapperTest {

    private static final Instant MEASURED_AT = Instant.parse("2026-12-05T01:45:00Z");
    private static final Instant ADMITTED_AT = Instant.parse("2026-12-02T03:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-05T08:00:00Z");

    private static BedRow occupiedBed() {
        return new BedRow("Bed-302A", "302", "DEP_INPATIENT", "Khoa Nội tổng hợp", "OCCUPIED", "BA-26-0001",
                "BN-26-0901", "Nguyễn Văn An", "NV-26-0005", "BS. Lê Thu Hà", "Viêm phổi", ADMITTED_AT,
                ADMITTED_AT.plusSeconds(600));
    }

    private static BedRow emptyBed(String status) {
        return new BedRow("Bed-303A", "303", "DEP_INPATIENT", "Khoa Nội tổng hợp", status,
                null, null, null, null, null, null, null, null);
    }

    private static BedReadingRow reading(String parameter, String value, String level) {
        return new BedReadingRow("BA-26-0001", MEASURED_AT, parameter,
                value == null ? null : new BigDecimal(value), level);
    }

    @Test
    @DisplayName("The label is the part of the bed code after the last dash")
    void labelOfTheBedCode() {
        assertThat(BedMapper.labelOf("Bed-302A")).isEqualTo("302A");
        assertThat(BedMapper.labelOf("G-KNOI-201A")).isEqualTo("201A");
        assertThat(BedMapper.labelOf("302A")).isEqualTo("302A");
        assertThat(BedMapper.labelOf("Bed-")).isEqualTo("Bed-");
    }

    @Test
    @DisplayName("An occupied bed lists the six parameters in a fixed order whatever order the rows came in")
    void sixReadingsInFixedOrder() {
        List<BedReadingRow> shuffled = List.of(
                reading("TEMPERATURE", "37.4", "NORMAL"), reading("SPO2", "88", "RED"),
                reading("PULSE_RATE", "112", "YELLOW"), reading("RESPIRATORY_RATE", "20", "NORMAL"),
                reading("DIASTOLIC_BP", "82", "NORMAL"), reading("SYSTOLIC_BP", "128", "NORMAL"));

        BedCardResponse card = BedMapper.toCard(occupiedBed(), shuffled);

        assertThat(card.readings()).extracting(BedCardResponse.VitalReading::parameter).containsExactly(
                "RESPIRATORY_RATE", "SPO2", "PULSE_RATE", "SYSTOLIC_BP", "DIASTOLIC_BP", "TEMPERATURE");
        assertThat(card.readings()).extracting(BedCardResponse.VitalReading::value)
                .containsExactly("20", "88", "112", "128", "82", "37.4");
        assertThat(card.cardStatus()).isEqualTo(BedCardStatus.CRITICAL);
        assertThat(card.measuredAt()).isEqualTo(MEASURED_AT);
        assertThat(card.patientCode()).isEqualTo("BN-26-0901");
        assertThat(card.bedLabel()).isEqualTo("302A");
    }

    @Test
    @DisplayName("A parameter with no row, or no value, is MISSING with no value")
    void missingParameters() {
        BedCardResponse card = BedMapper.toCard(occupiedBed(), List.of(
                reading("SPO2", "96", "NORMAL"), reading("TEMPERATURE", null, "MISSING")));

        assertThat(card.readings()).filteredOn(r -> r.value() == null).hasSize(5)
                .allSatisfy(reading -> assertThat(reading.level()).isEqualTo("MISSING"));
        assertThat(card.cardStatus()).isEqualTo(BedCardStatus.INCOMPLETE);
    }

    @Test
    @DisplayName("An occupied bed that has no sheet yet has six missing parameters and no time of measurement")
    void occupiedBedWithoutSheet() {
        BedCardResponse card = BedMapper.toCard(occupiedBed(), List.of());

        assertThat(card.readings()).hasSize(6).allSatisfy(r -> assertThat(r.level()).isEqualTo("MISSING"));
        assertThat(card.measuredAt()).isNull();
        assertThat(card.cardStatus()).isEqualTo(BedCardStatus.INCOMPLETE);
    }

    @Test
    @DisplayName("An empty bed has no patient, no time and no readings")
    void emptyBedCard() {
        BedCardResponse card = BedMapper.toCard(emptyBed("AVAILABLE"), List.of());

        assertThat(card.cardStatus()).isEqualTo(BedCardStatus.EMPTY);
        assertThat(card.inpatientId()).isNull();
        assertThat(card.patientName()).isNull();
        assertThat(card.measuredAt()).isNull();
        assertThat(card.readings()).isEmpty();
    }

    @Test
    @DisplayName("A bed waiting for disinfection is shown as MAINTENANCE on the board")
    void disinfectionShownAsMaintenance() {
        BedCardResponse card = BedMapper.toCard(emptyBed("PENDING_DISINFECTION"), List.of());

        assertThat(card.bedStatus()).isEqualTo(BedStatus.MAINTENANCE);
        assertThat(card.cardStatus()).isEqualTo(BedCardStatus.MAINTENANCE);
    }

    @Test
    @DisplayName("The detail adds the room, the department, the doctor, the diagnosis and the days in hospital")
    void detailOfAnOccupiedBed() {
        BedDetailResponse detail = BedMapper.toDetail(occupiedBed(), List.of(), NOW);

        assertThat(detail.roomNumber()).isEqualTo("302");
        assertThat(detail.departmentName()).isEqualTo("Khoa Nội tổng hợp");
        assertThat(detail.attendingDoctor().staffId()).isEqualTo("NV-26-0005");
        assertThat(detail.admissionDiagnosis()).isEqualTo("Viêm phổi");
        assertThat(detail.daysInHospital()).isEqualTo(3L);
        assertThat(detail.bedOccupiedSince()).isEqualTo(ADMITTED_AT.plusSeconds(600));
    }

    @Test
    @DisplayName("The detail of an empty bed has no doctor and no days in hospital")
    void detailOfAnEmptyBed() {
        BedDetailResponse detail = BedMapper.toDetail(emptyBed("AVAILABLE"), List.of(), NOW);

        assertThat(detail.attendingDoctor()).isNull();
        assertThat(detail.daysInHospital()).isNull();
        assertThat(detail.roomNumber()).isEqualTo("303");
    }

    @Test
    @DisplayName("The filters keep the order of the departments, put each room under its own department and sort rooms")
    void filtersGroupRoomsByDepartment() {
        Department ward = Department.builder().departmentCode("DEP_INPATIENT").departmentName("Khoa Nội tổng hợp").build();
        Department icu = Department.builder().departmentCode("DEP_ICU").departmentName("Khoa Hồi sức").build();
        Department empty = Department.builder().departmentCode("DEP_NEW").departmentName("Khoa mới").build();

        BedFilterResponse filters = BedMapper.toFilters(List.of(ward, icu, empty), List.of(
                new BedRoomRow("DEP_INPATIENT", "302"), new BedRoomRow("DEP_ICU", "P2"),
                new BedRoomRow("DEP_INPATIENT", "1010"), new BedRoomRow("DEP_INPATIENT", "301"),
                new BedRoomRow("DEP_INPATIENT", "9"), new BedRoomRow("DEP_ICU", "101"),
                new BedRoomRow("DEP_ICU", "P1")));

        assertThat(filters.departments()).extracting(BedFilterResponse.DepartmentRooms::departmentCode)
                .containsExactly("DEP_INPATIENT", "DEP_ICU", "DEP_NEW");
        assertThat(filters.departments().get(0).rooms()).containsExactly("9", "301", "302", "1010");
        assertThat(filters.departments().get(1).rooms()).containsExactly("101", "P1", "P2");
        assertThat(filters.departments().get(2).rooms()).isEmpty();
        assertThat(filters.departments().get(0).departmentName()).isEqualTo("Khoa Nội tổng hợp");
    }
}
