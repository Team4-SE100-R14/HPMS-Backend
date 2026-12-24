package com.hpms.integration.inpatient;

import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.service.security.token.JwtTokenService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The bed board over HTTP, against a real PostgreSQL: the beds, the patient in each and the latest vital signs. */
class BedBoardIntegrationTest extends AbstractIntegrationTest {

    private static final String URL = "/api/v1/beds";
    private static final Instant ADMITTED_AT = Instant.parse("2026-12-02T03:00:00Z");

    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private MedicalStaffRepository staffRepository;
    @Autowired private SystemAuditLogRepository auditLogRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;

    private record Ward(String departmentCode, String token, String doctorId) {
    }

    @Test
    @DisplayName("The board lists the beds of the ward, the ones that need attention first, with six readings each")
    void boardOfAWard() throws Exception {
        Ward ward = ward();
        bed(ward, "Bed-" + ward.departmentCode() + "-C", "AVAILABLE");
        bed(ward, "Bed-" + ward.departmentCode() + "-M", "MAINTENANCE");
        String stableBed = bed(ward, "Bed-" + ward.departmentCode() + "-B", "OCCUPIED");
        String criticalBed = bed(ward, "Bed-" + ward.departmentCode() + "-A", "OCCUPIED");
        String stableStay = stay(ward, stableBed);
        String criticalStay = stay(ward, criticalBed);
        sheet(stableStay, "NORMAL", "NORMAL", "NORMAL", "NORMAL", "NORMAL", "NORMAL");
        sheet(criticalStay, "NORMAL", "RED", "NORMAL", "NORMAL", "NORMAL", "YELLOW");

        board(ward.token(), "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(4))
                .andExpect(jsonPath("$.data[0].bedId").value(criticalBed))
                .andExpect(jsonPath("$.data[0].cardStatus").value("CRITICAL"))
                .andExpect(jsonPath("$.data[0].inpatientId").value(criticalStay))
                .andExpect(jsonPath("$.data[0].readings.length()").value(6))
                .andExpect(jsonPath("$.data[0].readings[0].parameter").value("RESPIRATORY_RATE"))
                .andExpect(jsonPath("$.data[0].readings[1].level").value("RED"))
                .andExpect(jsonPath("$.data[1].bedId").value(stableBed))
                .andExpect(jsonPath("$.data[1].cardStatus").value("STABLE"))
                .andExpect(jsonPath("$.data[2].cardStatus").value("EMPTY"))
                .andExpect(jsonPath("$.data[3].cardStatus").value("MAINTENANCE"));
    }

    @Test
    @DisplayName("The newest valid sheet decides the card: a voided sheet is ignored and an older one shows again")
    void voidedSheetFallsBackToThePreviousOne() throws Exception {
        Ward ward = ward();
        String bedId = bed(ward, "Bed-" + ward.departmentCode() + "-A", "OCCUPIED");
        String stay = stay(ward, bedId);
        sheet(stay, "NORMAL", "NORMAL", "NORMAL", "NORMAL", "NORMAL", "NORMAL");
        String redSheet = sheet(stay, "NORMAL", "NORMAL", "NORMAL", "NORMAL", "NORMAL", "RED");

        board(ward.token(), "").andExpect(jsonPath("$.data[0].cardStatus").value("CRITICAL"));

        jdbc.update("UPDATE vital_signs_record SET voided_at = now(), voided_by = ?, void_reason = 'Nhập nhầm chỉ số' "
                + "WHERE vitals_id = ?", ward.doctorId(), redSheet);

        board(ward.token(), "").andExpect(jsonPath("$.data[0].cardStatus").value("STABLE"));
    }

    @Test
    @DisplayName("A patient with no sheet is INCOMPLETE with six missing parameters; one missing value is INCOMPLETE too")
    void incompleteCards() throws Exception {
        Ward ward = ward();
        String noSheetBed = bed(ward, "Bed-" + ward.departmentCode() + "-A", "OCCUPIED");
        String partialBed = bed(ward, "Bed-" + ward.departmentCode() + "-B", "OCCUPIED");
        stay(ward, noSheetBed);
        String partialStay = stay(ward, partialBed);
        sheet(partialStay, "NORMAL", "NORMAL", "NORMAL", null, null, "NORMAL");

        board(ward.token(), "")
                .andExpect(jsonPath("$.data[0].cardStatus").value("INCOMPLETE"))
                .andExpect(jsonPath("$.data[0].measuredAt").doesNotExist())
                .andExpect(jsonPath("$.data[0].readings[0].level").value("MISSING"))
                .andExpect(jsonPath("$.data[1].cardStatus").value("INCOMPLETE"))
                .andExpect(jsonPath("$.data[1].readings[3].value").doesNotExist())
                .andExpect(jsonPath("$.data[1].readings[3].level").value("MISSING"));
    }

    @Test
    @DisplayName("A discharged patient no longer lies in the bed: the card is EMPTY")
    void dischargedPatientLeavesTheCard() throws Exception {
        Ward ward = ward();
        String bedId = bed(ward, "Bed-" + ward.departmentCode() + "-A", "AVAILABLE");
        String stay = stay(ward, bedId);
        jdbc.update("UPDATE inpatient_record SET status = 'DISCHARGED', discharge_date_time = now() "
                + "WHERE inpatient_id = ?", stay);

        board(ward.token(), "")
                .andExpect(jsonPath("$.data[0].cardStatus").value("EMPTY"))
                .andExpect(jsonPath("$.data[0].inpatientId").doesNotExist());
    }

    @Test
    @DisplayName("The status filter keeps the beds of that status; a foreign department is refused with INP_011")
    void filtersAndForeignDepartment() throws Exception {
        Ward ward = ward();
        bed(ward, "Bed-" + ward.departmentCode() + "-A", "AVAILABLE");
        bed(ward, "Bed-" + ward.departmentCode() + "-B", "MAINTENANCE");

        board(ward.token(), "?status=MAINTENANCE")
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].bedStatus").value("MAINTENANCE"));
        board(ward.token(), "?department=DEP_OTHER_" + shortId())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("INP_011"));
        board(ward.token(), "?status=FREE").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("The room filter keeps the beds of that room")
    void filtersByRoom() throws Exception {
        Ward ward = ward();
        bed(ward, "Bed-" + ward.departmentCode() + "-A", "AVAILABLE");
        jdbc.update("INSERT INTO bed (bed_id, room_number, department_code, bed_status) VALUES (?, '303', ?, "
                + "'AVAILABLE')", "Bed-" + ward.departmentCode() + "-B", ward.departmentCode());

        board(ward.token(), "?room=303")
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].bedId").value("Bed-" + ward.departmentCode() + "-B"));
        board(ward.token(), "?room=999").andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("The filters list the departments of the token with their rooms in order, an empty department too")
    void filtersOfTheToken() throws Exception {
        Ward ward = ward();
        bed(ward, "Bed-" + ward.departmentCode() + "-A", "AVAILABLE");
        for (String room : new String[]{"1010", "9", "301"}) {
            jdbc.update("INSERT INTO bed (bed_id, room_number, department_code, bed_status) VALUES (?, ?, ?, "
                    + "'AVAILABLE')", "Bed-" + ward.departmentCode() + "-R" + room, room, ward.departmentCode());
        }
        String emptyWard = "DEP_E_" + shortId();
        jdbc.update("INSERT INTO department (department_code, department_name, department_type, has_beds) "
                + "VALUES (?, ?, 'INPATIENT', TRUE)", emptyWard, "Khoa " + emptyWard);
        String token = jwtTokenService.issueAccessToken("usr_" + UUID.randomUUID(), "NURSE",
                "ses_" + UUID.randomUUID(), List.of(ward.departmentCode(), emptyWard, "DEP_NOT_INPATIENT"));

        board(token, "/filters")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.departments.length()").value(2))
                .andExpect(jsonPath("$.data.departments[?(@.departmentCode=='" + ward.departmentCode()
                        + "')].rooms[*]", contains("9", "301", "302", "1010")))
                .andExpect(jsonPath("$.data.departments[?(@.departmentCode=='" + emptyWard + "')].rooms[*]", hasSize(0)));
    }

    @Test
    @DisplayName("Nurses of another department see none of these beds")
    void otherDepartmentSeesNothing() throws Exception {
        Ward ward = ward();
        bed(ward, "Bed-" + ward.departmentCode() + "-A", "AVAILABLE");

        board(ward().token(), "").andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("The detail of a bed carries the room, the doctor in charge, the diagnosis and the days in hospital")
    void detailOfABed() throws Exception {
        Ward ward = ward();
        String bedId = bed(ward, "Bed-" + ward.departmentCode() + "-A", "OCCUPIED");
        String stay = stay(ward, bedId);
        sheet(stay, "NORMAL", "NORMAL", "NORMAL", "NORMAL", "NORMAL", "NORMAL");

        board(ward.token(), "/" + bedId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roomNumber").value("302"))
                .andExpect(jsonPath("$.data.departmentCode").value(ward.departmentCode()))
                .andExpect(jsonPath("$.data.attendingDoctor.staffId").value(ward.doctorId()))
                .andExpect(jsonPath("$.data.admissionDiagnosis").value("Viêm phổi"))
                .andExpect(jsonPath("$.data.daysInHospital").isNumber())
                .andExpect(jsonPath("$.data.bedOccupiedSince").exists())
                .andExpect(jsonPath("$.data.readings.length()").value(6));
    }

    @Test
    @DisplayName("A bed that does not exist and a bed of another department are both INP_010")
    void unknownAndForeignBed() throws Exception {
        Ward ward = ward();
        String bedId = bed(ward, "Bed-" + ward.departmentCode() + "-A", "AVAILABLE");

        board(ward.token(), "/Bed-none-" + shortId())
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("INP_010"));
        board(ward().token(), "/" + bedId)
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("INP_010"));
    }

    @Test
    @DisplayName("Reading the board is traced with the count and never with a patient")
    void readingIsAudited() throws Exception {
        Ward ward = ward();
        String bedId = bed(ward, "Bed-" + ward.departmentCode() + "-A", "OCCUPIED");
        stay(ward, bedId);

        board(ward.token(), "").andExpect(status().isOk());

        assertThat(auditLogRepository.findAll()).filteredOn(entry -> "bed".equals(entry.getDataEntity())
                        && entry.getChangeDiff() != null && entry.getChangeDiff().contains(ward.departmentCode()))
                .singleElement().satisfies(entry -> {
                    assertThat(entry.getChangeDiff()).contains("\"resultCount\": \"1\"");
                    assertThat(entry.getChangeDiff()).doesNotContain("Test Patient");
                });
    }

    @Test
    @DisplayName("Only nurses and doctors read the board")
    void otherRolesAreRefused() throws Exception {
        String token = jwtTokenService.issueAccessToken("usr_" + UUID.randomUUID(), "ADMIN",
                "ses_" + UUID.randomUUID(), List.of());

        board(token, "").andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    private static String shortId() {
        return UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private ResultActions board(String token, String pathOrQuery) throws Exception {
        return mockMvc.perform(get(URL + pathOrQuery).header("Authorization", "Bearer " + token));
    }

    /** A ward of its own, a doctor in it and a nurse token that carries it, so that tests do not see each other. */
    private Ward ward() {
        String code = "DEP_B_" + shortId();
        jdbc.update("INSERT INTO department (department_code, department_name, department_type, has_beds) "
                + "VALUES (?, ?, 'INPATIENT', TRUE)", code, "Khoa " + code);
        UserAccount account = userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID()).username("u_" + UUID.randomUUID().toString().substring(0, 12))
                .passwordHash("not-used").role("NURSE").isActive(true).build());
        MedicalStaff doctor = staffRepository.save(MedicalStaff.builder()
                .staffId("stf_" + UUID.randomUUID()).account(account).fullName("Doctor " + code)
                .dateOfBirth(LocalDate.of(1980, 1, 1)).gender("MALE").phoneNumber("enc_" + UUID.randomUUID())
                .address("1 Test Street").role("DOCTOR").build());
        String token = jwtTokenService.issueAccessToken(account.getUserId(), "NURSE", "ses_" + UUID.randomUUID(),
                List.of(code));
        return new Ward(code, token, doctor.getStaffId());
    }

    private String bed(Ward ward, String bedId, String status) {
        jdbc.update("INSERT INTO bed (bed_id, room_number, department_code, bed_status) VALUES (?, '302', ?, ?)",
                bedId, ward.departmentCode(), status);
        return bedId;
    }

    /** A patient under treatment in the bed, with an open stay on it. */
    private String stay(Ward ward, String bedId) {
        return stay(ward, bedId, "pat_" + UUID.randomUUID(), "Test Patient", "inp_" + UUID.randomUUID());
    }

    private String stay(Ward ward, String bedId, String patientId, String patientName, String inpatientId) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            Patient patient = Patient.builder().patientId(patientId).fullName(patientName)
                    .dateOfBirth(LocalDate.of(1990, 1, 1)).gender("FEMALE").phoneNumber("enc_" + UUID.randomUUID())
                    .address("2 Test Street").emergencyContactName("Test Contact")
                    .emergencyContactPhone("enc_" + UUID.randomUUID()).build();
            entityManager.persist(patient);
            entityManager.persist(HealthRecord.builder().recordId("rec_" + patientId).patient(patient).build());
        });
        jdbc.update("INSERT INTO inpatient_record (inpatient_id, record_id, admission_date_time, "
                        + "admitting_department_code, admission_diagnosis, status, attending_doctor_id, current_bed_id) "
                        + "VALUES (?, ?, ?, ?, 'Viêm phổi', 'UNDER_TREATMENT', ?, ?)",
                inpatientId, "rec_" + patientId, Timestamp.from(ADMITTED_AT), ward.departmentCode(),
                ward.doctorId(), bedId);
        jdbc.update("INSERT INTO bed_usage_history (history_id, inpatient_id, bed_id, start_time) VALUES (?, ?, ?, ?)",
                "bu_" + UUID.randomUUID(), inpatientId, bedId, Timestamp.from(ADMITTED_AT.plusSeconds(600)));
        return inpatientId;
    }

    private static final String[] PARAMETERS = {"RESPIRATORY_RATE", "SPO2", "PULSE_RATE", "SYSTOLIC_BP",
            "DIASTOLIC_BP", "TEMPERATURE"};
    private static final String[] NORMAL_VALUES = {"18", "97", "80", "120", "80", "36.8"};

    /**
     * An evaluated sheet of the patient: one result per parameter, in the order of {@link #PARAMETERS}, at the given
     * levels. A level of null means the parameter was not measured.
     */
    private String sheet(String inpatientId, String respiratory, String spo2, String pulse,
                         String systolic, String diastolic, String temperature) {
        String vitalsId = "vit_" + UUID.randomUUID();
        Instant measuredAt = Instant.now().minusSeconds(60);
        jdbc.update("INSERT INTO vital_signs_record (vitals_id, inpatient_id, measurement_context, "
                + "recorded_date_time, spo2, consciousness_level) VALUES (?, ?, 'INPATIENT', ?, 97, 'A')",
                vitalsId, inpatientId, Timestamp.from(measuredAt));
        String[] levels = {respiratory, spo2, pulse, systolic, diastolic, temperature};
        for (int index = 0; index < PARAMETERS.length; index++) {
            boolean measured = levels[index] != null;
            jdbc.update("INSERT INTO vital_parameter_result (result_id, vitals_id, inpatient_id, parameter_name, "
                            + "measured_value, threshold_level, measured_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                    "vr_" + UUID.randomUUID(), vitalsId, inpatientId, PARAMETERS[index],
                    measured ? new BigDecimal(NORMAL_VALUES[index]) : null,
                    measured ? levels[index] : "MISSING", Timestamp.from(measuredAt));
        }
        return vitalsId;
    }
}
