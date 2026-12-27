package com.hpms.integration.account;

import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.entity.analytics.SystemAuditLog;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiField;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.security.pii.PiiProtector;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Patient self-registration end to end over HTTP (H2, full Spring context), with no token, as a patient at home
 * would call it, followed by a real sign-in with the new account.
 */
class PatientRegistrationIntegrationTest extends AbstractIntegrationTest {

    private static final LocalDate DATE_OF_BIRTH = LocalDate.of(1995, 7, 4);
    private static final String PASSWORD = "Patient#Pass123";
    @Autowired private PiiProtector protector;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private PatientRepository patientRepository;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private SystemAuditLogRepository auditLogRepository;

    private record Record(String code, String citizenId) {
    }

    @Test
    @DisplayName("A patient with matching details gets an account linked to the record and can start signing in")
    void registersAndSignsIn() throws Exception {
        Record record = newRecord();

        register(record.code(), record.citizenId(), DATE_OF_BIRTH, PASSWORD, address())
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.patientCode").value(record.code()))
                .andExpect(jsonPath("$.data.username").value(record.code()))
                .andExpect(jsonPath("$.data.password").doesNotExist());

        UserAccount account = userRepository.findByUsername(record.code()).orElseThrow();
        assertThat(account.getRole()).isEqualTo("PATIENT");
        assertThat(account.getIsActive()).isTrue();
        assertThat(account.getMfaEnrolled()).isFalse();
        assertThat(account.getMustChangePassword()).isFalse();
        assertThat(passwordEncoder.matches(PASSWORD, account.getPasswordHash())).isTrue();
        assertThat(patientRepository.findAccountByPatientId(record.code())).map(UserAccount::getUserId)
                .contains(account.getUserId());

        assertThat(auditLogRepository.findAll()).filteredOn(entry -> record.code().equals(entry.getTargetId()))
                .singleElement().satisfies((SystemAuditLog entry) -> {
                    assertThat(entry.getActionType()).isEqualTo("ADD");
                    assertThat(entry.getDataEntity()).isEqualTo("patient_account");
                    assertThat(entry.getOutcome()).isEqualTo("SUCCESS");
                    assertThat(entry.getChangeDiff().replace(" ", ""))
                            .contains("\"healthDataConsent\":\"true\"")
                            .doesNotContain(PASSWORD, record.citizenId());
                });

        // The new login works: the patient code is the username, and MFA enrolment comes next
        mockMvc.perform(post("/api/v1/auth/patient/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + record.code() + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nextStep").value("MFA_SETUP"));
    }

    @Test
    @DisplayName("A second registration for the same record is rejected")
    void cannotRegisterTwice() throws Exception {
        Record record = newRecord();
        register(record.code(), record.citizenId(), DATE_OF_BIRTH, PASSWORD, address()).andExpect(status().isCreated());

        register(record.code(), record.citizenId(), DATE_OF_BIRTH, "Another#Pass456", address())
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errorCode").value("ACC_012"));

        assertThat(userRepository.findByUsername(record.code()).orElseThrow().getPasswordHash())
                .satisfies(hash -> assertThat(passwordEncoder.matches(PASSWORD, hash)).isTrue());
    }

    @Test
    @DisplayName("Every kind of mismatch gets an identical answer, so nothing about the records can be learned")
    void mismatchesAreIndistinguishable() throws Exception {
        Record record = newRecord();
        Record registered = newRecord();
        register(registered.code(), registered.citizenId(), DATE_OF_BIRTH, PASSWORD, address()).andExpect(status().isCreated());

        String unknownCode = body(register("BN-00-" + digits(8), record.citizenId(), DATE_OF_BIRTH, PASSWORD, address()));
        String wrongBirthDate = body(register(record.code(), record.citizenId(), DATE_OF_BIRTH.plusDays(1), PASSWORD, address()));
        String wrongCitizenId = body(register(record.code(), "001" + digits(9), DATE_OF_BIRTH, PASSWORD, address()));
        String alreadyRegistered = body(register(registered.code(), registered.citizenId(), DATE_OF_BIRTH, PASSWORD, address()));

        for (String answer : new String[] {unknownCode, wrongBirthDate, wrongCitizenId, alreadyRegistered}) {
            assertThat(answer).contains("\"errorCode\":\"ACC_012\"");
            assertThat(strip(answer)).isEqualTo(strip(unknownCode));
        }
        // None of them used up the real record
        register(record.code(), record.citizenId(), DATE_OF_BIRTH, PASSWORD, address()).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("Malformed input is a plain validation error and never reaches the record")
    void validatesInput() throws Exception {
        Record record = newRecord();

        register(record.code(), record.citizenId(), DATE_OF_BIRTH, "weak", address())
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("SYS_002"));
        register(record.code(), "123", DATE_OF_BIRTH, PASSWORD, address()).andExpect(status().isBadRequest());
        register(record.code(), record.citizenId(), LocalDate.now().plusDays(1), PASSWORD, address())
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/public/patient-accounts").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/public/patient-accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"patientCode\":\"" + record.code() + "\",\"citizenId\":\"" + record.citizenId()
                                + "\",\"dateOfBirth\":\"" + DATE_OF_BIRTH + "\",\"password\":\"" + PASSWORD
                                + "\",\"healthDataConsent\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SYS_002"))
                .andExpect(jsonPath("$.data.healthDataConsent").exists());
        mockMvc.perform(post("/api/v1/public/patient-accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"patientCode\":\"" + record.code() + "\",\"citizenId\":\"" + record.citizenId()
                                + "\",\"dateOfBirth\":\"" + DATE_OF_BIRTH + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SYS_002"))
                .andExpect(jsonPath("$.data.healthDataConsent").exists());

        assertThat(userRepository.findByUsername(record.code())).isEmpty();
    }

    @Test
    @DisplayName("Five wrong guesses at a patient code block it for everyone, even with the right details")
    void limitsGuessesPerCode() throws Exception {
        Record record = newRecord();

        for (int i = 0; i < 5; i++) {
            register(record.code(), "001" + digits(9), DATE_OF_BIRTH, PASSWORD, address())
                    .andExpect(status().isUnprocessableEntity());
        }

        register(record.code(), record.citizenId(), DATE_OF_BIRTH, PASSWORD, address())
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.errorCode").value("ACC_013"));
        assertThat(userRepository.findByUsername(record.code())).isEmpty();
    }

    @Test
    @DisplayName("One address cannot keep trying different codes forever")
    void limitsGuessesPerAddress() throws Exception {
        String address = address();

        for (int i = 0; i < 30; i++) {
            register("BN-00-" + digits(8), "001" + digits(9), DATE_OF_BIRTH, PASSWORD, address)
                    .andExpect(status().isUnprocessableEntity());
        }

        register("BN-00-" + digits(8), "001" + digits(9), DATE_OF_BIRTH, PASSWORD, address)
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.errorCode").value("ACC_013"));
        // A different address is unaffected
        register("BN-00-" + digits(8), "001" + digits(9), DATE_OF_BIRTH, PASSWORD, address())
                .andExpect(status().isUnprocessableEntity());
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** A reception-created record: the citizen id is stored encrypted with its blind index, as intake must do. */
    private Record newRecord() {
        String code = "BN-26-" + digits(8);
        String citizenId = "079" + digits(9);
        patientRepository.save(Patient.builder()
                .patientId(code).fullName("Test Patient").dateOfBirth(DATE_OF_BIRTH).gender("FEMALE")
                .citizenId(protector.protect(PiiField.CITIZEN_ID, citizenId).ciphertext())
                .citizenIdHash(protector.searchHash(PiiField.CITIZEN_ID, citizenId))
                .phoneNumber(protector.protect(PiiField.PHONE_NUMBER, "0" + digits(9)).ciphertext())
                .address("2 Test Street").emergencyContactName("Contact")
                .emergencyContactPhone(protector.protect(PiiField.EMERGENCY_CONTACT_PHONE, "0" + digits(9)).ciphertext())
                .build());
        return new Record(code, citizenId);
    }

    private ResultActions register(String code, String citizenId, LocalDate dateOfBirth, String password,
                                   String remoteAddress) throws Exception {
        return mockMvc.perform(post("/api/v1/public/patient-accounts")
                .with(request -> {
                    request.setRemoteAddr(remoteAddress);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"patientCode\":\"" + code + "\",\"citizenId\":\"" + citizenId + "\",\"dateOfBirth\":\""
                        + dateOfBirth + "\",\"password\":\"" + password + "\",\"healthDataConsent\":true}"));
    }

    private static String body(ResultActions result) throws Exception {
        MvcResult mvc = result.andExpect(status().isUnprocessableEntity()).andReturn();
        return mvc.getResponse().getContentAsString();
    }

    /** The answer without its timestamp, which legitimately differs. */
    private static String strip(String answer) {
        return answer.replaceAll("\"timestamp\":\"[^\"]*\",?", "");
    }

    /** A fresh address per call, so tests do not eat each other's per-address allowance. */
    private static String address() {
        return "198.51.100." + ThreadLocalRandom.current().nextInt(1, 255) + "-" + UUID.randomUUID();
    }

    private static String digits(int length) {
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < length; i++) {
            digits.append(ThreadLocalRandom.current().nextInt(10));
        }
        return digits.toString();
    }
}
