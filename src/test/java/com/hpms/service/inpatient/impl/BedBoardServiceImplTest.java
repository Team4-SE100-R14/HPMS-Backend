package com.hpms.service.inpatient.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.response.inpatient.BedCardResponse;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.dto.response.inpatient.BedFilterResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.BedCardStatus;
import com.hpms.enums.BedStatus;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.inpatient.BedReadingRow;
import com.hpms.repository.inpatient.BedRepository;
import com.hpms.repository.inpatient.BedRoomRow;
import com.hpms.repository.inpatient.BedRow;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.encounter.Caller;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiBlindIndex;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.pii.impl.AesGcmPiiCipher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The bed board: whose departments are read, in what order the cards come, and what is traced. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BedBoardServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-05T08:00:00Z");
    private static final Instant MEASURED_AT = Instant.parse("2026-12-05T01:45:00Z");

    @Mock private BedRepository bedRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private PatientRepository patientRepository;
    @Mock private AccountAuditRecorder audit;

    private PiiProtector protector;
    private BedBoardServiceImpl service;

    @BeforeEach
    void setUp() {
        byte[] key = new byte[32];
        protector = new PiiProtector(new AesGcmPiiCipher(key), new PiiBlindIndex(key));
        service = new BedBoardServiceImpl(bedRepository, departmentRepository, patientRepository, protector,
                audit, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static Caller nurseOf(String... departments) {
        return new Caller("usr_nurse", "NURSE", Set.of(departments));
    }

    private static BedRow occupied(String bedId, String inpatientId) {
        return new BedRow(bedId, "302", "DEP_INPATIENT", "Khoa Nội tổng hợp", "OCCUPIED", inpatientId,
                "BN-26-0901", "Nguyễn Văn An", "NV-26-0005", "BS. Lê Thu Hà", "Viêm phổi",
                NOW.minusSeconds(3 * 86400L), NOW.minusSeconds(3 * 86400L));
    }

    private static BedRow free(String bedId, String status) {
        return new BedRow(bedId, "303", "DEP_INPATIENT", "Khoa Nội tổng hợp", status,
                null, null, null, null, null, null, null, null);
    }

    private static BedReadingRow normal(String inpatientId, String parameter, String value) {
        return new BedReadingRow(inpatientId, MEASURED_AT, parameter, new BigDecimal(value), "NORMAL");
    }

    private static List<BedReadingRow> sixNormal(String inpatientId) {
        return List.of(normal(inpatientId, "RESPIRATORY_RATE", "18"), normal(inpatientId, "SPO2", "97"),
                normal(inpatientId, "PULSE_RATE", "80"), normal(inpatientId, "SYSTOLIC_BP", "120"),
                normal(inpatientId, "DIASTOLIC_BP", "80"), normal(inpatientId, "TEMPERATURE", "36.8"));
    }

    @Test
    @DisplayName("The cards come with the ones that need attention first, then by bed code")
    void cardsAreSortedByPriority() {
        BedReadingRow redSpo2 = new BedReadingRow("BA-2", MEASURED_AT, "SPO2", new BigDecimal("88"), "RED");
        when(bedRepository.findBedRows(any(), eq("UNDER_TREATMENT"))).thenReturn(List.of(
                free("Bed-303A", "AVAILABLE"), occupied("Bed-301A", "BA-1"), occupied("Bed-302A", "BA-2"),
                free("Bed-303B", "MAINTENANCE")));
        when(bedRepository.findLatestReadings(any())).thenReturn(
                List.of(sixNormal("BA-1").get(0), sixNormal("BA-1").get(1), redSpo2));

        List<BedCardResponse> cards = service.listBeds(nurseOf("DEP_INPATIENT"), null, null, null);

        assertThat(cards).extracting(BedCardResponse::bedId)
                .containsExactly("Bed-302A", "Bed-301A", "Bed-303A", "Bed-303B");
        assertThat(cards).extracting(BedCardResponse::cardStatus).containsExactly(
                BedCardStatus.CRITICAL, BedCardStatus.INCOMPLETE, BedCardStatus.EMPTY, BedCardStatus.MAINTENANCE);
    }

    @Test
    @DisplayName("Only the departments in the token are read, and the readings are read once for all the patients")
    void readsTheCallersDepartmentsOnce() {
        when(bedRepository.findBedRows(any(), anyString())).thenReturn(
                List.of(occupied("Bed-301A", "BA-1"), occupied("Bed-302A", "BA-2")));
        when(bedRepository.findLatestReadings(any())).thenReturn(List.of());

        service.listBeds(nurseOf("DEP_INPATIENT", "DEP_ICU"), null, null, null);

        verify(bedRepository).findBedRows(Set.of("DEP_INPATIENT", "DEP_ICU"), "UNDER_TREATMENT");
        verify(bedRepository).findLatestReadings(List.of("BA-1", "BA-2"));
    }

    @Test
    @DisplayName("A board of empty beds reads no vital signs at all")
    void noReadingsQueryWhenNobodyLies() {
        when(bedRepository.findBedRows(any(), anyString())).thenReturn(List.of(free("Bed-303A", "AVAILABLE")));

        service.listBeds(nurseOf("DEP_INPATIENT"), null, null, null);

        verify(bedRepository, never()).findLatestReadings(any());
    }

    @Test
    @DisplayName("The status filter keeps the beds of that status")
    void filtersByStatus() {
        when(bedRepository.findBedRows(any(), anyString())).thenReturn(List.of(
                free("Bed-303A", "AVAILABLE"), free("Bed-303B", "MAINTENANCE"), free("Bed-303C", "MAINTENANCE")));

        assertThat(service.listBeds(nurseOf("DEP_INPATIENT"), null, null, BedStatus.MAINTENANCE))
                .extracting(BedCardResponse::bedId).containsExactly("Bed-303B", "Bed-303C");
        assertThat(service.listBeds(nurseOf("DEP_INPATIENT"), null, null, BedStatus.AVAILABLE))
                .extracting(BedCardResponse::bedId).containsExactly("Bed-303A");
    }

    @Test
    @DisplayName("The room filter keeps the beds of that room, and only their patients' vital signs are read")
    void filtersByRoom() {
        BedRow inRoom302 = occupied("Bed-302A", "BA-2");
        BedRow inRoom303 = new BedRow("Bed-303A", "303", "DEP_INPATIENT", "Khoa Nội tổng hợp", "OCCUPIED", "BA-3",
                "BN-26-0045", "Hoàng Thị E", "NV-26-0005", "BS. Lê Thu Hà", "Viêm phổi", NOW, NOW);
        when(bedRepository.findBedRows(any(), anyString())).thenReturn(List.of(inRoom302, inRoom303));
        when(bedRepository.findLatestReadings(any())).thenReturn(List.of());

        assertThat(service.listBeds(nurseOf("DEP_INPATIENT"), null, "302", null))
                .extracting(BedCardResponse::bedId).containsExactly("Bed-302A");
        verify(bedRepository).findLatestReadings(List.of("BA-2"));
        assertThat(service.listBeds(nurseOf("DEP_INPATIENT"), null, "999", null)).isEmpty();
    }

    @Test
    @DisplayName("The filters offer the inpatient departments of the caller with their rooms, nothing traced")
    void filtersOfTheCaller() {
        Department ward = Department.builder().departmentCode("DEP_INPATIENT").departmentName("Khoa Nội tổng hợp")
                .departmentType("INPATIENT").hasBeds(true).build();
        when(departmentRepository.findByDepartmentCodeInAndHasBedsTrueOrderByDepartmentName(any()))
                .thenReturn(List.of(ward));
        when(bedRepository.findRooms(any())).thenReturn(List.of(
                new BedRoomRow("DEP_INPATIENT", "303"), new BedRoomRow("DEP_INPATIENT", "302")));

        BedFilterResponse filters = service.getFilters(nurseOf("DEP_INPATIENT", "DEP_CLINIC"));

        assertThat(filters.departments()).singleElement().satisfies(department -> {
            assertThat(department.departmentCode()).isEqualTo("DEP_INPATIENT");
            assertThat(department.rooms()).containsExactly("302", "303");
        });
        verify(departmentRepository).findByDepartmentCodeInAndHasBedsTrueOrderByDepartmentName(
                Set.of("DEP_INPATIENT", "DEP_CLINIC"));
        verifyNoInteractions(audit);
    }

    @Test
    @DisplayName("A caller without a department gets no filters and the database is not asked")
    void noFiltersWithoutDepartments() {
        assertThat(service.getFilters(new Caller("usr_nurse", "NURSE", null)).departments()).isEmpty();
        assertThat(service.getFilters(nurseOf()).departments()).isEmpty();

        verifyNoInteractions(departmentRepository);
        verifyNoInteractions(bedRepository);
    }

    @Test
    @DisplayName("A caller without a department reads nothing and the database is not asked")
    void callerWithoutDepartments() {
        assertThat(service.listBeds(new Caller("usr_nurse", "NURSE", null), null, null, null)).isEmpty();
        assertThat(service.listBeds(nurseOf(), null, null, null)).isEmpty();

        verifyNoInteractions(bedRepository);
    }

    @Test
    @DisplayName("A department that is not the caller's is refused, traced, and not read")
    void foreignDepartmentIsRefused() {
        assertThatThrownBy(() -> service.listBeds(nurseOf("DEP_INPATIENT"), "DEP_CARDIOLOGY", null, null))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("INP_011"));

        verify(audit).recordRefusal(eq("usr_nurse"), eq(AuditConstants.ACTION_VIEW),
                eq(AuditConstants.ENTITY_BED_BOARD), isNull(), anyString());
        verifyNoInteractions(bedRepository);
    }

    @Test
    @DisplayName("The reading of the board is traced with the departments and the count, never a patient")
    void listingIsTraced() {
        when(bedRepository.findBedRows(any(), anyString())).thenReturn(List.of(free("Bed-303A", "AVAILABLE")));

        service.listBeds(nurseOf("DEP_INPATIENT"), "DEP_INPATIENT", null, null);

        verify(audit).record(eq("usr_nurse"), eq(AuditConstants.ACTION_VIEW), eq(AuditConstants.ENTITY_BED_BOARD),
                isNull(), argThat(details ->
                        details.contains("DEP_INPATIENT") && details.contains("\"resultCount\":\"1\"")
                                && !details.contains("Nguyễn")));
    }

    @Test
    @DisplayName("The detail of a bed of the caller's department carries the readings, days in hospital, masked PII and BHYT")
    void detailOfABed() {
        when(bedRepository.findBedRow("Bed-302A", "UNDER_TREATMENT"))
                .thenReturn(Optional.of(occupied("Bed-302A", "BA-1")));
        when(bedRepository.findLatestReadings(List.of("BA-1"))).thenReturn(sixNormal("BA-1"));
        when(patientRepository.findById("BN-26-0901")).thenReturn(Optional.of(Patient.builder()
                .patientId("BN-26-0901")
                .fullName("Nguyễn Văn An")
                .citizenId(protector.encrypt("079085000123"))
                .phoneNumber(protector.encrypt("0901234567"))
                .healthInsuranceNumber(protector.encrypt("DN4791234567890"))
                .emergencyContactName("Nguyễn Thị Bình")
                .emergencyContactPhone(protector.encrypt("0912345999"))
                .build()));

        BedDetailResponse detail = service.getBed(nurseOf("DEP_INPATIENT"), "Bed-302A");

        assertThat(detail.cardStatus()).isEqualTo(BedCardStatus.STABLE);
        assertThat(detail.daysInHospital()).isEqualTo(3L);
        assertThat(detail.readings()).hasSize(6);
        assertThat(detail.citizenIdMasked()).isEqualTo("079xxxxxx123");
        assertThat(detail.phoneNumberMasked()).isEqualTo("090xxxx567");
        assertThat(detail.healthInsuranceNumber()).isEqualTo("DN4791234567890");
        assertThat(detail.emergencyContactName()).isEqualTo("Nguyễn Thị Bình");
        assertThat(detail.emergencyContactPhoneMasked()).isEqualTo("091xxxx999");
        verify(audit).record(eq("usr_nurse"), eq(AuditConstants.ACTION_VIEW), eq(AuditConstants.ENTITY_BED_BOARD),
                eq("Bed-302A"), anyString());
    }

    @Test
    @DisplayName("A bed that does not exist and a bed of another department are both answered INP_010")
    void unknownOrForeignBed() {
        when(bedRepository.findBedRow(eq("Bed-999"), anyString())).thenReturn(Optional.empty());
        when(bedRepository.findBedRow(eq("Bed-302A"), anyString()))
                .thenReturn(Optional.of(occupied("Bed-302A", "BA-1")));

        for (String bedId : List.of("Bed-999", "Bed-302A")) {
            assertThatThrownBy(() -> service.getBed(nurseOf("DEP_CARDIOLOGY"), bedId))
                    .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("INP_010"));
        }
        verify(audit, times(2)).recordRefusal(eq("usr_nurse"),
                eq(AuditConstants.ACTION_VIEW), eq(AuditConstants.ENTITY_BED_BOARD), anyString(), anyString());
    }

    @Test
    @DisplayName("A bed code longer than the audit column is cut when the refusal is traced")
    void longBedCodeIsCutInTheAudit() {
        when(bedRepository.findBedRow(anyString(), anyString())).thenReturn(Optional.empty());
        String tooLong = "B".repeat(200);

        assertThatThrownBy(() -> service.getBed(nurseOf("DEP_INPATIENT"), tooLong))
                .isInstanceOf(AppException.class);

        verify(audit).recordRefusal(eq("usr_nurse"), eq(AuditConstants.ACTION_VIEW),
                eq(AuditConstants.ENTITY_BED_BOARD), eq("B".repeat(50)), anyString());
    }
}
