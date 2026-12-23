package com.hpms.integration.inpatient;

import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.auth.UserAccount;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.service.security.token.JwtTokenService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The choices of the admission form over HTTP, against a real PostgreSQL. */
class InpatientDepartmentIntegrationTest extends AbstractIntegrationTest {

    private static final String DEPARTMENTS_URL = "/api/v1/inpatient-departments";

    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private MedicalStaffRepository staffRepository;
    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("Only the active departments of the inpatient type are listed")
    void listsOnlyActiveInpatientDepartments() throws Exception {
        String suffix = shortId();
        department("DEP_IN_" + suffix, "INPATIENT", true);
        department("DEP_OLD_" + suffix, "INPATIENT", false);
        department("DEP_OUT_" + suffix, "OUTPATIENT", true);

        mockMvcGet(DEPARTMENTS_URL, "NURSE")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.departmentCode=='DEP_IN_" + suffix + "')]", hasSize(1)))
                .andExpect(jsonPath("$.data[?(@.departmentCode=='DEP_OLD_" + suffix + "')]", hasSize(0)))
                .andExpect(jsonPath("$.data[?(@.departmentCode=='DEP_OUT_" + suffix + "')]", hasSize(0)));
    }

    @Test
    @DisplayName("The doctors of a department are those with an active account, by profile or by the staff list")
    void listsActiveDoctorsOfTheDepartment() throws Exception {
        String suffix = shortId();
        String ward = "DEP_IN_" + suffix;
        department(ward, "INPATIENT", true);
        department("DEP_OTHER_" + suffix, "INPATIENT", true);
        MedicalStaff byProfile = staff("DOCTOR", true, "Bác sĩ A " + suffix, ward);
        MedicalStaff byStaffList = staff("DOCTOR", true, "Bác sĩ B " + suffix, null);
        jdbc.update("INSERT INTO staff_department (id, department_code, staff_id) VALUES (?, ?, ?)",
                "sd_" + UUID.randomUUID(), ward, byStaffList.getStaffId());
        staff("DOCTOR", false, "Bác sĩ đã khóa " + suffix, ward);
        staff("NURSE", true, "Điều dưỡng " + suffix, ward);
        staff("DOCTOR", true, "Bác sĩ khoa khác " + suffix, "DEP_OTHER_" + suffix);

        mockMvcGet(DEPARTMENTS_URL + "/" + ward + "/doctors", "DOCTOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].staffId").value(byProfile.getStaffId()))
                .andExpect(jsonPath("$.data[1].staffId").value(byStaffList.getStaffId()));
    }

    @Test
    @DisplayName("A department that is not an active inpatient one is refused with INP_002")
    void refusesDepartmentsThatTakeNoInpatients() throws Exception {
        String suffix = shortId();
        department("DEP_OLD_" + suffix, "INPATIENT", false);
        department("DEP_OUT_" + suffix, "OUTPATIENT", true);

        for (String code : new String[]{"DEP_OLD_" + suffix, "DEP_OUT_" + suffix, "DEP_NONE_" + suffix}) {
            mockMvcGet(DEPARTMENTS_URL + "/" + code + "/doctors", "DOCTOR")
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("INP_002"));
        }
    }

    private ResultActions mockMvcGet(String url, String role) throws Exception {
        String token = jwtTokenService.issueAccessToken("usr_" + UUID.randomUUID(), role,
                "ses_" + UUID.randomUUID(), List.of());
        return mockMvc.perform(get(url).header("Authorization", "Bearer " + token));
    }

    private void department(String code, String type, boolean active) {
        jdbc.update("INSERT INTO department (department_code, department_name, department_type, has_beds, is_active) "
                + "VALUES (?, ?, ?, ?, ?)", code, "Khoa " + code, type, "INPATIENT".equals(type), active);
    }

    private MedicalStaff staff(String role, boolean activeAccount, String fullName, String profileDepartment) {
        UserAccount user = userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID()).username("u_" + UUID.randomUUID().toString().substring(0, 12))
                .passwordHash("not-used").role(role).isActive(activeAccount).build());
        MedicalStaff profile = staffRepository.save(MedicalStaff.builder()
                .staffId("stf_" + UUID.randomUUID()).account(user).fullName(fullName)
                .dateOfBirth(LocalDate.of(1980, 1, 1)).gender("MALE").phoneNumber("enc_" + UUID.randomUUID())
                .address("1 Test Street").role(role).build());
        if (profileDepartment != null) {
            jdbc.update("UPDATE medical_staff SET department_code = ? WHERE staff_id = ?",
                    profileDepartment, profile.getStaffId());
        }
        return profile;
    }

    private static String shortId() {
        return UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}
