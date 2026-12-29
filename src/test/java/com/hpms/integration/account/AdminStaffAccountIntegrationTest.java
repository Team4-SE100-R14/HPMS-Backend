package com.hpms.integration.account;

import com.hpms.constant.AuthConstants;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.entity.analytics.SystemAuditLog;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.auth.MfaRecoveryCode;
import com.hpms.entity.auth.Session;
import com.hpms.entity.auth.UserAccount;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.MfaRecoveryCodeRepository;
import com.hpms.repository.auth.SessionRepository;
import com.hpms.repository.auth.StaffDepartmentRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.service.security.lockout.LoginAttemptTracker;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.token.JwtTokenService;
import com.hpms.service.security.token.TokenRevocationStore;
import com.hpms.util.PasswordPolicy;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Staff account management end to end over HTTP (H2, full Spring context): real tokens, real PII protection,
 * real sessions and real audit rows.
 */
class AdminStaffAccountIntegrationTest extends AbstractIntegrationTest {
    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private PiiProtector protector;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private TokenRevocationStore revocationStore;
    @Autowired private LoginAttemptTracker loginAttempts;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private MedicalStaffRepository staffRepository;
    @Autowired private StaffDepartmentRepository staffDepartmentRepository;
    @Autowired private SessionRepository sessionRepository;
    @Autowired private MfaRecoveryCodeRepository recoveryCodeRepository;
    @Autowired private SystemAuditLogRepository auditLogRepository;
    @Autowired private com.hpms.repository.auth.DepartmentRepository departmentRepository;

    private record Admin(UserAccount user, String token) {
    }

    // ------------------------------------------------------------------
    // Create
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Create should return the staff code and a temporary password once, and store only protected data")
    void createsAStaffAccount() throws Exception {
        Admin admin = admin();
        String department = department();
        String phone = phone();
        String citizenId = citizenId();

        ResultActions result = create(admin, body("Nguyễn Văn An", phone, citizenId, "DOCTOR", department))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.data.account.staffId").value(org.hamcrest.Matchers.matchesPattern("NV-\\d{2}-\\d{4,}")))
                .andExpect(jsonPath("$.data.account.role").value("DOCTOR"))
                .andExpect(jsonPath("$.data.account.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.account.mfaEnrolled").value(false))
                .andExpect(jsonPath("$.data.account.mustChangePassword").value(true))
                .andExpect(jsonPath("$.data.account.departmentCodes[0]").value(department))
                .andExpect(jsonPath("$.data.account.phoneNumberMasked").value(phone.substring(0, 3) + "xxxx" + phone.substring(7)))
                .andExpect(jsonPath("$.data.account.citizenIdMasked").value(citizenId.substring(0, 3) + "xxxxxx" + citizenId.substring(9)));
        String json = result.andReturn().getResponse().getContentAsString();
        String staffId = JsonPath.read(json, "$.data.account.staffId");
        String temporaryPassword = JsonPath.read(json, "$.data.temporaryPassword");

        // The response never carries the plaintext identity numbers
        assertThat(json).doesNotContain(phone, citizenId);
        assertThat(PasswordPolicy.isValid(temporaryPassword)).isTrue();

        UserAccount account = userRepository.findByUsername(staffId).orElseThrow();
        assertThat(passwordEncoder.matches(temporaryPassword, account.getPasswordHash())).isTrue();
        assertThat(account.getPasswordHash()).doesNotContain(temporaryPassword);
        assertThat(account.getRole()).isEqualTo("DOCTOR");
        assertThat(account.getIsActive()).isTrue();
        assertThat(account.getMfaEnabled()).isTrue();
        assertThat(account.getMfaEnrolled()).isFalse();
        assertThat(account.getMustChangePassword()).isTrue();

        MedicalStaff staff = staffRepository.findById(staffId).orElseThrow();
        assertThat(staff.getPhoneNumber()).isNotEqualTo(phone);
        assertThat(protector.reveal(staff.getPhoneNumber())).isEqualTo(phone);
        assertThat(protector.reveal(staff.getCitizenId())).isEqualTo(citizenId);
        assertThat(staff.getPhoneNumberHash()).isEqualTo(protector.searchHash(com.hpms.enums.PiiField.PHONE_NUMBER, phone));
        assertThat(staff.getDepartment().getDepartmentCode()).isEqualTo(department);
        assertThat(staffDepartmentRepository.findByStaff_StaffIdIn(List.of(staffId))).hasSize(1);

        assertThat(auditsFor(staffId, "ADD")).singleElement().satisfies(entry -> {
            assertThat(entry.getOutcome()).isEqualTo("SUCCESS");
            assertThat(entry.getDataEntity()).isEqualTo("staff_account");
            assertThat(entry.getChangeDiff()).contains("DOCTOR", department);
            assertThat(entry.getChangeDiff()).doesNotContain(phone, citizenId, temporaryPassword);
        });
    }

    @Test
    @DisplayName("Consecutive creates should get consecutive staff codes")
    void staffCodesAreConsecutive() throws Exception {
        Admin admin = admin();
        String department = department();

        String first = staffIdOf(create(admin, body("Lê Thị Bình", phone(), null, "NURSE", department)));
        String second = staffIdOf(create(admin, body("Trần Văn Cường", phone(), null, "NURSE", department)));

        assertThat(number(second)).isEqualTo(number(first) + 1);
        assertThat(first.substring(0, 6)).isEqualTo(second.substring(0, 6));
    }

    @Test
    @DisplayName("Create should accept a staff member without a citizen id and several departments")
    void createsWithOptionalFieldsOmitted() throws Exception {
        Admin admin = admin();
        String departmentA = department();
        String departmentB = department();

        create(admin, body("Phạm Thị Dung", phone(), null, "RECEPTIONIST", departmentA, departmentB))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.account.citizenIdMasked").doesNotExist())
                .andExpect(jsonPath("$.data.account.departmentCodes.length()").value(2));
    }

    @Test
    @DisplayName("Duplicate phone or citizen id should be refused with its own code")
    void refusesDuplicates() throws Exception {
        Admin admin = admin();
        String department = department();
        String phone = phone();
        String citizenId = citizenId();
        create(admin, body("Hoàng Văn Em", phone, citizenId, "DOCTOR", department)).andExpect(status().isCreated());

        create(admin, body("Hoàng Văn Em", phone, citizenId(), "DOCTOR", department))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("ACC_002"));
        create(admin, body("Hoàng Văn Em", phone(), citizenId, "DOCTOR", department))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("ACC_003"));
    }

    @Test
    @DisplayName("Create should reject bad input: admin role, unknown department, missing or malformed fields")
    void rejectsBadInput() throws Exception {
        Admin admin = admin();
        String department = department();

        create(admin, body("Võ Thị Giang", phone(), null, "ADMIN", department)).andExpect(status().isBadRequest());
        create(admin, body("Võ Thị Giang", phone(), null, "DOCTOR", "DEP_NOPE_" + UUID.randomUUID()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("ACC_005"));
        create(admin, body("Võ Thị Giang", "12345", null, "DOCTOR", department))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("SYS_002"));
        create(admin, body("Võ Thị Giang", phone(), "123", "DOCTOR", department)).andExpect(status().isBadRequest());
        create(admin, body("Nguyen123", phone(), null, "DOCTOR", department)).andExpect(status().isBadRequest());
        create(admin, "{}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("SYS_002"));
        create(admin, body("Võ Thị Giang", phone(), null, "DOCTOR")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Only administrators may manage staff accounts")
    void requiresAdminRole() throws Exception {
        String doctorToken = tokenFor("DOCTOR");

        mockMvc.perform(withBearer(post("/api/v1/admin/staff-accounts"), doctorToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(withBearer(get("/api/v1/admin/staff-accounts"), doctorToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/staff-accounts")).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------
    // Read
    // ------------------------------------------------------------------

    @Test
    @DisplayName("List should filter by role, status, department and text, page, and never show plaintext PII")
    void listsAndFilters() throws Exception {
        Admin admin = admin();
        String department = department();
        String phone = phone();
        String doctor = staffIdOf(create(admin, body("Đặng Văn Hùng", phone, citizenId(), "DOCTOR", department)));
        String nurse = staffIdOf(create(admin, body("Bùi Thị Lan", phone(), null, "NURSE", department)));
        String receptionist = staffIdOf(create(admin, body("Lý Văn Minh", phone(), null, "RECEPTIONIST", department)));
        lock(admin, nurse, "Nghỉ việc theo quyết định số 12").andExpect(status().isOk());

        String inDepartment = "/api/v1/admin/staff-accounts?departmentCode=" + department;
        String all = mockMvc.perform(withBearer(get(inDepartment), admin.token())).andExpect(status().isOk())
                .andExpect(jsonPath("$.pagination.totalElements").value(3))
                .andReturn().getResponse().getContentAsString();
        assertThat(all).doesNotContain(phone);
        assertThat((List<String>) JsonPath.read(all, "$.data[*].staffId")).containsExactlyInAnyOrder(doctor, nurse, receptionist);

        list(admin, inDepartment + "&role=DOCTOR").andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].staffId").value(doctor));
        list(admin, inDepartment + "&status=LOCKED").andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].staffId").value(nurse))
                .andExpect(jsonPath("$.data[0].status").value("LOCKED"));
        list(admin, inDepartment + "&status=ACTIVE").andExpect(jsonPath("$.data.length()").value(2));
        list(admin, inDepartment + "&q=hùng").andExpect(jsonPath("$.data.length()").value(1));
        list(admin, inDepartment + "&q=" + receptionist).andExpect(jsonPath("$.data.length()").value(1));
        list(admin, inDepartment + "&q=" + phone).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].staffId").value(doctor));
        list(admin, inDepartment + "&q=%25").andExpect(jsonPath("$.data.length()").value(0));

        list(admin, inDepartment + "&size=2&page=0").andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.pagination.hasNext").value(true));
        list(admin, inDepartment + "&size=2&page=1").andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.pagination.hasNext").value(false));
    }

    @Test
    @DisplayName("Create and update reject mismatched role/department assignments (PARACLINICAL vs clinical roles) with ACC_016")
    void rejectsRoleDepartmentMismatch() throws Exception {
        Admin admin = admin();
        String clinicalDept = department();
        String clsDept = "DEP_CLS_" + UUID.randomUUID().toString().substring(0, 8);
        departmentRepository.save(Department.builder().departmentCode(clsDept).departmentName("Khoa Cận lâm sàng")
                .departmentType("PARACLINICAL").build());

        // Clinical/front-desk roles cannot be assigned to PARACLINICAL
        for (String role : List.of("DOCTOR", "NURSE", "RECEPTIONIST")) {
            create(admin, body("Nhân Viên Test", phone(), null, role, clsDept))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("ACC_016"));
        }

        // PARACLINICAL_TECHNICIAN cannot be assigned to clinical departments, but can be assigned to PARACLINICAL
        create(admin, body("KTV Sai Khoa", phone(), null, "PARACLINICAL_TECHNICIAN", clinicalDept))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ACC_016"));

        String doctorId = staffIdOf(create(admin, body("BS Hợp Lệ", phone(), null, "DOCTOR", clinicalDept)));
        String techId = staffIdOf(create(admin, body("KTV Hợp Lệ", phone(), null, "PARACLINICAL_TECHNICIAN", clsDept)));

        // Updating departments to mismatched types is also refused with ACC_016
        mockMvc.perform(withBearer(patch("/api/v1/admin/staff-accounts/" + doctorId), admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"departmentCodes\":[\"" + clinicalDept + "\",\"" + clsDept + "\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ACC_016"));

        mockMvc.perform(withBearer(patch("/api/v1/admin/staff-accounts/" + techId), admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"departmentCodes\":[\"" + clinicalDept + "\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ACC_016"));
    }

    @Test
    @DisplayName("List should reject invalid filters and paging instead of failing")
    void listValidatesParameters() throws Exception {
        Admin admin = admin();

        for (String query : List.of("role=GOD", "status=DELETED", "size=0", "size=1000", "page=-1")) {
            mockMvc.perform(withBearer(get("/api/v1/admin/staff-accounts?" + query), admin.token()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("SYS_006"));
        }
    }

    @Test
    @DisplayName("Get should return one staff member, or 404")
    void getsOne() throws Exception {
        Admin admin = admin();
        String staffId = staffIdOf(create(admin, body("Ngô Thị Oanh", phone(), null, "NURSE", department())));

        mockMvc.perform(withBearer(get("/api/v1/admin/staff-accounts/" + staffId), admin.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.staffId").value(staffId))
                .andExpect(jsonPath("$.data.fullName").value("Ngô Thị Oanh"));
        mockMvc.perform(withBearer(get("/api/v1/admin/staff-accounts/NV-00-0000"), admin.token()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("ACC_001"));
    }

    // ------------------------------------------------------------------
    // Update
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Update should change details and departments, keep the role, and audit before and after without PII")
    void updates() throws Exception {
        Admin admin = admin();
        String oldDepartment = department();
        String newDepartment = department();
        String oldPhone = phone();
        String newPhone = phone();
        String staffId = staffIdOf(create(admin, body("Trương Văn Phúc", oldPhone, null, "DOCTOR", oldDepartment)));

        patchStaff(admin, staffId, "{\"fullName\":\"Trương Văn Phước\",\"phoneNumber\":\"" + newPhone + "\","
                + "\"address\":\"12 Lê Lợi\",\"departmentCodes\":[\"" + newDepartment + "\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fullName").value("Trương Văn Phước"))
                .andExpect(jsonPath("$.data.address").value("12 Lê Lợi"))
                .andExpect(jsonPath("$.data.role").value("DOCTOR"))
                .andExpect(jsonPath("$.data.departmentCodes.length()").value(1))
                .andExpect(jsonPath("$.data.departmentCodes[0]").value(newDepartment))
                .andExpect(jsonPath("$.data.phoneNumberMasked").value(newPhone.substring(0, 3) + "xxxx" + newPhone.substring(7)));

        MedicalStaff staff = staffRepository.findById(staffId).orElseThrow();
        assertThat(protector.reveal(staff.getPhoneNumber())).isEqualTo(newPhone);
        assertThat(staff.getDepartment().getDepartmentCode()).isEqualTo(newDepartment);
        assertThat(auditsFor(staffId, "UPDATE")).singleElement().satisfies(entry -> {
            assertThat(entry.getChangeDiff()).contains("fullName", "address", "phoneNumber", "departments", "changed",
                    oldDepartment, newDepartment);
            assertThat(entry.getChangeDiff()).doesNotContain("Trương Văn Phúc", "Trương Văn Phước", "12 Lê Lợi",
                    oldPhone, newPhone);
        });
    }

    @Test
    @DisplayName("Update should support clearing the citizen id and should not audit a change that changes nothing")
    void updateEdgeCases() throws Exception {
        Admin admin = admin();
        String staffId = staffIdOf(create(admin, body("Đinh Thị Quyên", phone(), citizenId(), "NURSE", department())));

        patchStaff(admin, staffId, "{\"citizenId\":\"\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.citizenIdMasked").doesNotExist());
        MedicalStaff staff = staffRepository.findById(staffId).orElseThrow();
        assertThat(staff.getCitizenId()).isNull();
        assertThat(staff.getCitizenIdHash()).isNull();

        long audits = auditsFor(staffId, "UPDATE").size();
        patchStaff(admin, staffId, "{\"fullName\":\"Đinh Thị Quyên\"}").andExpect(status().isOk());
        assertThat(auditsFor(staffId, "UPDATE")).hasSize((int) audits);

        patchStaff(admin, staffId, "{}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("ACC_010"));
        patchStaff(admin, staffId, "{\"role\":\"ADMIN\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ACC_010"));
        patchStaff(admin, "NV-00-0000", "{\"fullName\":\"Ai Đó\"}").andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Update should refuse a phone or citizen id that belongs to another staff member")
    void updateRefusesDuplicates() throws Exception {
        Admin admin = admin();
        String department = department();
        String takenPhone = phone();
        String takenCitizenId = citizenId();
        create(admin, body("Mai Văn Sơn", takenPhone, takenCitizenId, "DOCTOR", department)).andExpect(status().isCreated());
        String staffId = staffIdOf(create(admin, body("Cao Thị Trang", phone(), null, "NURSE", department)));

        patchStaff(admin, staffId, "{\"phoneNumber\":\"" + takenPhone + "\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("ACC_002"));
        patchStaff(admin, staffId, "{\"citizenId\":\"" + takenCitizenId + "\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("ACC_003"));
        // Re-sending the member's own phone is not a conflict
        MedicalStaff staff = staffRepository.findById(staffId).orElseThrow();
        patchStaff(admin, staffId, "{\"phoneNumber\":\"" + protector.reveal(staff.getPhoneNumber()) + "\"}")
                .andExpect(status().isOk());
    }

    // ------------------------------------------------------------------
    // Lock and unlock
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Lock should disable the login, end every session at once and be audited with its reason")
    void locksAndEndsSessions() throws Exception {
        Admin admin = admin();
        String staffId = staffIdOf(create(admin, body("Vũ Văn Uy", phone(), null, "DOCTOR", department())));
        UserAccount account = userRepository.findByUsername(staffId).orElseThrow();
        Session laptop = session(account);
        Session phone = session(account);

        lock(admin, staffId, "Nghỉ việc, \"bàn giao\" xong").andExpect(status().isOk());

        assertThat(userRepository.findById(account.getUserId()).orElseThrow().getIsActive()).isFalse();
        for (Session session : List.of(laptop, phone)) {
            assertThat(sessionRepository.findById(session.getId()).orElseThrow().getRevokeAt()).isNotNull();
            assertThat(revocationStore.isSessionRevoked(session.getId())).isTrue();
        }
        assertThat(auditsFor(staffId, "LOCK")).singleElement().satisfies(entry -> {
            assertThat(entry.getOutcome()).isEqualTo("SUCCESS");
            assertThat(entry.getChangeDiff()).contains("Nghỉ việc", "\\\"bàn giao\\\"");
        });

        lock(admin, staffId, "Lần hai").andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("ACC_007"));
        list(admin, "/api/v1/admin/staff-accounts/" + staffId).andExpect(jsonPath("$.data.status").value("LOCKED"));
    }

    @Test
    @DisplayName("Lock should require a reason and should refuse the administrator's own account, auditing the attempt")
    void lockValidation() throws Exception {
        Admin admin = admin();
        String staffId = staffIdOf(create(admin, body("Đoàn Thị Xuân", phone(), null, "NURSE", department())));

        mockMvc.perform(withBearer(post("/api/v1/admin/staff-accounts/" + staffId + "/lock"), admin.token())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"  \"}"))
                .andExpect(status().isBadRequest());
        lock(admin, "NV-00-0000", "không có").andExpect(status().isNotFound());

        String ownStaffId = staffProfileFor(admin);
        lock(admin, ownStaffId, "tự khoá").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACC_006"));
        assertThat(userRepository.findById(admin.user().getUserId()).orElseThrow().getIsActive()).isTrue();
        assertThat(auditsFor(ownStaffId, "LOCK")).singleElement().satisfies(entry -> {
            assertThat(entry.getOutcome()).isEqualTo("FAILURE");
            assertThat(entry.getChangeDiff()).contains("SELF_MANAGEMENT");
        });
    }

    @Test
    @DisplayName("Unlock should re-enable the login and clear the failed-login counter")
    void unlocks() throws Exception {
        Admin admin = admin();
        String staffId = staffIdOf(create(admin, body("Lương Văn Yên", phone(), null, "DOCTOR", department())));
        UserAccount account = userRepository.findByUsername(staffId).orElseThrow();
        for (int i = 0; i < AuthConstants.MAX_FAILED_LOGIN_ATTEMPTS_STAFF; i++) {
            loginAttempts.recordFailure(account.getUserId(), AuthConstants.MAX_FAILED_LOGIN_ATTEMPTS_STAFF);
        }
        assertThat(loginAttempts.isLocked(account.getUserId())).isTrue();

        unlock(admin, staffId).andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("ACC_008"));
        lock(admin, staffId, "Vi phạm an ninh").andExpect(status().isOk());
        unlock(admin, staffId).andExpect(status().isOk());

        assertThat(userRepository.findById(account.getUserId()).orElseThrow().getIsActive()).isTrue();
        assertThat(loginAttempts.isLocked(account.getUserId())).isFalse();
        assertThat(auditsFor(staffId, "UPDATE")).anySatisfy(entry -> assertThat(entry.getChangeDiff()).contains("unlock"));
    }

    @Test
    @DisplayName("A staff profile without a login cannot be locked")
    void staffWithoutAccount() throws Exception {
        Admin admin = admin();
        MedicalStaff orphan = staffRepository.save(MedicalStaff.builder()
                .staffId("NV-98-" + ThreadLocalRandom.current().nextInt(1000, 9999)).fullName("Không Tài Khoản")
                .dateOfBirth(LocalDate.of(1990, 1, 1)).gender("MALE").phoneNumber("enc_" + UUID.randomUUID())
                .address("1 Test").role("NURSE").build());

        lock(admin, orphan.getStaffId(), "thử").andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ACC_009"));
        list(admin, "/api/v1/admin/staff-accounts/" + orphan.getStaffId())
                .andExpect(jsonPath("$.data.status").value("NO_ACCOUNT"));
    }

    // ------------------------------------------------------------------
    // Credential resets
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Reset password should give a new temporary password, force a change and end every session")
    void resetsPassword() throws Exception {
        Admin admin = admin();
        String staffId = staffIdOf(create(admin, body("Kiều Thị Zung", phone(), null, "NURSE", department())));
        UserAccount account = userRepository.findByUsername(staffId).orElseThrow();
        String oldHash = account.getPasswordHash();
        account.setMustChangePassword(false);
        userRepository.save(account);
        Session session = session(account);

        ResultActions result = postAdmin(admin, "/" + staffId + "/reset-password", null)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.staffId").value(staffId));
        String temporaryPassword = JsonPath.read(result.andReturn().getResponse().getContentAsString(),
                "$.data.temporaryPassword");

        UserAccount after = userRepository.findById(account.getUserId()).orElseThrow();
        assertThat(PasswordPolicy.isValid(temporaryPassword)).isTrue();
        assertThat(passwordEncoder.matches(temporaryPassword, after.getPasswordHash())).isTrue();
        assertThat(after.getPasswordHash()).isNotEqualTo(oldHash);
        assertThat(after.getMustChangePassword()).isTrue();
        assertThat(sessionRepository.findById(session.getId()).orElseThrow().getRevokeAt()).isNotNull();
        assertThat(auditsFor(staffId, "UPDATE")).anySatisfy(entry -> {
            assertThat(entry.getChangeDiff()).contains("resetPassword");
            assertThat(entry.getChangeDiff()).doesNotContain(temporaryPassword);
        });

        postAdmin(admin, "/" + staffProfileFor(admin) + "/reset-password", null).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACC_006"));
    }

    @Test
    @DisplayName("Reset password should also lift the lockout caused by failed sign-ins")
    void resetPasswordLiftsTheLoginLockout() throws Exception {
        Admin admin = admin();
        String staffId = staffIdOf(create(admin, body("Phan Thị Kim", phone(), null, "NURSE", department())));
        UserAccount account = userRepository.findByUsername(staffId).orElseThrow();
        for (int i = 0; i < AuthConstants.MAX_FAILED_LOGIN_ATTEMPTS_STAFF; i++) {
            loginAttempts.recordFailure(account.getUserId(), AuthConstants.MAX_FAILED_LOGIN_ATTEMPTS_STAFF);
        }
        assertThat(loginAttempts.isLocked(account.getUserId())).isTrue();

        postAdmin(admin, "/" + staffId + "/reset-password", null).andExpect(status().isOk());

        assertThat(loginAttempts.isLocked(account.getUserId())).isFalse();
    }

    @Test
    @DisplayName("Reset MFA should clear the enrolment, the secret and the recovery codes, and end every session")
    void resetsMfa() throws Exception {
        Admin admin = admin();
        String staffId = staffIdOf(create(admin, body("Tạ Văn Ái", phone(), null, "DOCTOR", department())));
        UserAccount account = userRepository.findByUsername(staffId).orElseThrow();
        account.setMfaEnrolled(true);
        account.setMfaSecretEncrypted("encrypted-secret");
        account.setRecoveryCodeRemaining(8);
        userRepository.save(account);
        recoveryCodeRepository.save(MfaRecoveryCode.builder().recoveryCodeId("mrc_" + UUID.randomUUID())
                .user(account).codeHash("hash-" + UUID.randomUUID()).build());
        Session session = session(account);

        postAdmin(admin, "/" + staffId + "/reset-mfa", "{\"reason\":\"Mất điện thoại, đã xác minh trực tiếp\"}")
                .andExpect(status().isOk());

        UserAccount after = userRepository.findById(account.getUserId()).orElseThrow();
        assertThat(after.getMfaEnrolled()).isFalse();
        assertThat(after.getMfaSecretEncrypted()).isNull();
        assertThat(after.getRecoveryCodeRemaining()).isZero();
        assertThat(recoveryCodeRepository.countByUser_UserIdAndIsUsedFalse(account.getUserId())).isZero();
        assertThat(sessionRepository.findById(session.getId()).orElseThrow().getRevokeAt()).isNotNull();
        assertThat(auditsFor(staffId, "RESET_MFA")).singleElement().satisfies(entry -> {
            assertThat(entry.getOutcome()).isEqualTo("SUCCESS");
            assertThat(entry.getChangeDiff()).contains("Mất điện thoại");
        });
    }

    @Test
    @DisplayName("Reset MFA should need a justification of at least 10 characters and never apply to oneself")
    void resetMfaRules() throws Exception {
        Admin admin = admin();
        String staffId = staffIdOf(create(admin, body("Hồ Thị Bích", phone(), null, "NURSE", department())));

        postAdmin(admin, "/" + staffId + "/reset-mfa", "{\"reason\":\"ngắn\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("ACC_011"));
        postAdmin(admin, "/" + staffId + "/reset-mfa", "{\"reason\":\"   chín chữ  \"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("ACC_011"));
        postAdmin(admin, "/" + staffId + "/reset-mfa", "{}").andExpect(status().isBadRequest());

        String ownStaffId = staffProfileFor(admin);
        postAdmin(admin, "/" + ownStaffId + "/reset-mfa", "{\"reason\":\"Tôi muốn tự đặt lại cho mình\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACC_006"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("do một Quản trị viên khác")));
        assertThat(auditsFor(ownStaffId, "RESET_MFA")).singleElement().satisfies(entry ->
                assertThat(entry.getOutcome()).isEqualTo("FAILURE"));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static MockHttpServletRequestBuilder withBearer(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token);
    }

    private ResultActions create(Admin admin, String body) throws Exception {
        return mockMvc.perform(withBearer(post("/api/v1/admin/staff-accounts"), admin.token())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions postAdmin(Admin admin, String path, String body) throws Exception {
        MockHttpServletRequestBuilder request = withBearer(post("/api/v1/admin/staff-accounts" + path), admin.token());
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mockMvc.perform(request);
    }

    private ResultActions patchStaff(Admin admin, String staffId, String body) throws Exception {
        return mockMvc.perform(withBearer(patch("/api/v1/admin/staff-accounts/" + staffId), admin.token())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions list(Admin admin, String url) throws Exception {
        return mockMvc.perform(withBearer(get(url), admin.token())).andExpect(status().isOk());
    }

    private ResultActions lock(Admin admin, String staffId, String reason) throws Exception {
        return postAdmin(admin, "/" + staffId + "/lock", "{\"reason\":\"" + reason.replace("\"", "\\\"") + "\"}");
    }

    private ResultActions unlock(Admin admin, String staffId) throws Exception {
        return postAdmin(admin, "/" + staffId + "/unlock", null);
    }

    private static String body(String fullName, String phone, String citizenId, String role, String... departments) {
        StringBuilder json = new StringBuilder("{\"fullName\":\"").append(fullName)
                .append("\",\"dateOfBirth\":\"1988-03-14\",\"gender\":\"FEMALE\",\"phoneNumber\":\"").append(phone)
                .append("\",\"address\":\"45 Nguyễn Huệ, Quận 1\",\"role\":\"").append(role).append("\"");
        if (citizenId != null) {
            json.append(",\"citizenId\":\"").append(citizenId).append("\"");
        }
        if (departments.length > 0) {
            json.append(",\"departmentCodes\":[");
            for (int i = 0; i < departments.length; i++) {
                json.append(i == 0 ? "" : ",").append("\"").append(departments[i]).append("\"");
            }
            json.append("]");
        }
        return json.append("}").toString();
    }

    private String staffIdOf(ResultActions created) throws Exception {
        created.andExpect(status().isCreated());
        return JsonPath.read(created.andReturn().getResponse().getContentAsString(), "$.data.account.staffId");
    }

    private static int number(String staffId) {
        return Integer.parseInt(staffId.substring(staffId.lastIndexOf('-') + 1));
    }

    private static String phone() {
        return "0" + digits(9);
    }

    private static String citizenId() {
        return "001" + digits(9);
    }

    private static String digits(int length) {
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < length; i++) {
            digits.append(ThreadLocalRandom.current().nextInt(10));
        }
        return digits.toString();
    }

    private String department() {
        String code = "DEP_T_" + UUID.randomUUID().toString().substring(0, 8);
        departmentRepository.save(Department.builder().departmentCode(code).departmentName("Test " + code)
                .departmentType("OUTPATIENT").build());
        return code;
    }

    private Admin admin() {
        UserAccount user = account("ADMIN");
        return new Admin(user, jwtTokenService.issueAccessToken(user.getUserId(), "ADMIN", "ses_" + UUID.randomUUID(), List.of()));
    }

    private String tokenFor(String role) {
        UserAccount user = account(role);
        return jwtTokenService.issueAccessToken(user.getUserId(), role, "ses_" + UUID.randomUUID(), List.of());
    }

    private UserAccount account(String role) {
        return userRepository.save(UserAccount.builder().userId("usr_" + UUID.randomUUID())
                .username("u_" + UUID.randomUUID().toString().substring(0, 12)).passwordHash("not-used")
                .role(role).isActive(true).build());
    }

    /** A staff profile for the administrator's own account, so the "not on yourself" rules can be exercised. */
    private String staffProfileFor(Admin admin) {
        return staffRepository.findStaffIdByAccountId(admin.user().getUserId()).orElseGet(() ->
                staffRepository.save(MedicalStaff.builder()
                        .staffId("NV-97-" + ThreadLocalRandom.current().nextInt(1000, 9999)).account(admin.user())
                        .fullName("Quản Trị Viên").dateOfBirth(LocalDate.of(1985, 5, 5)).gender("OTHER")
                        .phoneNumber("enc_" + UUID.randomUUID()).address("1 Test").role("ADMIN").build()).getStaffId());
    }

    private Session session(UserAccount account) {
        String id = "ses_" + UUID.randomUUID();
        return sessionRepository.save(Session.builder().id(id).user(account)
                .refreshToken(UUID.randomUUID().toString().replace("-", ""))
                .expiredAt(Instant.now().plus(Duration.ofDays(7))).familyId(id).build());
    }

    private List<SystemAuditLog> auditsFor(String staffId, String action) {
        return auditLogRepository.findAll().stream()
                .filter(entry -> action.equals(entry.getActionType()) && staffId.equals(entry.getTargetId()))
                .toList();
    }
}
