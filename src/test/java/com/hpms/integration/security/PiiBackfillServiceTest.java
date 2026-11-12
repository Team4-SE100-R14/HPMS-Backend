package com.hpms.integration.security;

import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.service.security.pii.PiiBackfillService;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiField;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.patient.PatientRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PiiBackfillServiceTest extends AbstractIntegrationTest {

    @Autowired private PiiBackfillService backfill;
    @Autowired private PiiProtector protector;
    @Autowired private PatientRepository patientRepository;
    @Autowired private MedicalStaffRepository staffRepository;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;

    private Patient plaintextPatient(String suffix) {
        return patientRepository.save(Patient.builder()
                .patientId("pat_" + suffix).fullName("Seed Patient")
                .dateOfBirth(LocalDate.of(1995, 7, 4)).gender("MALE")
                .citizenId("079095" + suffix.substring(0, 6)).phoneNumber("0905" + suffix.substring(0, 6))
                .address("24 Riverside Avenue").healthInsuranceNumber("DN47" + suffix.substring(0, 6))
                .emergencyContactName("Sarah").emergencyContactPhone("0906" + suffix.substring(0, 6))
                .build());
    }

    private static String digits() {
        return String.valueOf(100000 + (int) (Math.random() * 899999));
    }

    @Test
    @DisplayName("Should encrypt plaintext patient rows and fill their blind indexes and masked copies")
    void protectsPlaintextPatients() {
        String suffix = digits();
        Patient seeded = plaintextPatient(suffix);
        String citizenId = seeded.getCitizenId();
        String phone = seeded.getPhoneNumber();

        backfill.run();

        Patient after = patientRepository.findById(seeded.getPatientId()).orElseThrow();
        assertThat(after.getCitizenId()).isNotEqualTo(citizenId);
        assertThat(protector.reveal(after.getCitizenId())).isEqualTo(citizenId);
        assertThat(protector.reveal(after.getPhoneNumber())).isEqualTo(phone);
        assertThat(protector.reveal(after.getEmergencyContactPhone())).isEqualTo("0906" + suffix);
        assertThat(protector.reveal(after.getHealthInsuranceNumber())).isEqualTo("DN47" + suffix);
        assertThat(after.getCitizenIdHash()).isEqualTo(protector.searchHash(PiiField.CITIZEN_ID, citizenId));
        assertThat(after.getPhoneNumberHash()).isEqualTo(protector.searchHash(PiiField.PHONE_NUMBER, phone));
        assertThat(after.getHealthInsuranceNumberHash())
                .isEqualTo(protector.searchHash(PiiField.HEALTH_INSURANCE_NUMBER, "DN47" + suffix));
        assertThat(after.getCitizenIdMasked()).isEqualTo(citizenId.substring(0, 3) + "xxxxxx" + citizenId.substring(9));
        assertThat(after.getPhoneNumberMasked()).isEqualTo(phone.substring(0, 3) + "xxxx" + phone.substring(7));
        assertThat(after.getEmergencyContactPhoneMasked()).startsWith("090").contains("x");
    }

    @Test
    @DisplayName("Should encrypt plaintext staff rows")
    void protectsPlaintextStaff() {
        String suffix = digits();
        MedicalStaff staff = staffRepository.save(MedicalStaff.builder()
                .staffId("stf_" + suffix + UUID.randomUUID()).fullName("Seed Doctor")
                .dateOfBirth(LocalDate.of(1982, 8, 20)).gender("MALE")
                .citizenId("001082" + suffix).phoneNumber("0902" + suffix).address("45 Clinical Way")
                .role("DOCTOR").build());

        backfill.run();

        MedicalStaff after = staffRepository.findById(staff.getStaffId()).orElseThrow();
        assertThat(protector.reveal(after.getCitizenId())).isEqualTo("001082" + suffix);
        assertThat(protector.reveal(after.getPhoneNumber())).isEqualTo("0902" + suffix);
        assertThat(after.getCitizenIdHash()).isEqualTo(protector.searchHash(PiiField.CITIZEN_ID, "001082" + suffix));
        assertThat(after.getPhoneNumberHash()).isEqualTo(protector.searchHash(PiiField.PHONE_NUMBER, "0902" + suffix));
        assertThat(after.getCitizenIdMasked()).isEqualTo("001xxxxxx" + suffix.substring(3));
        assertThat(after.getPhoneNumberMasked()).isEqualTo("090xxxx" + suffix.substring(3));
    }

    @Test
    @DisplayName("Running again should change nothing: ciphertext stays exactly as it was")
    void isIdempotent() {
        Patient seeded = plaintextPatient(digits());
        backfill.run();
        Patient first = patientRepository.findById(seeded.getPatientId()).orElseThrow();

        PiiBackfillService.Result second = backfill.run();

        Patient again = patientRepository.findById(seeded.getPatientId()).orElseThrow();
        assertThat(again.getCitizenId()).isEqualTo(first.getCitizenId());
        assertThat(again.getPhoneNumber()).isEqualTo(first.getPhoneNumber());
        assertThat(again.getCitizenIdHash()).isEqualTo(first.getCitizenIdHash());
        assertThat(second.patientsUpdated()).isZero();
        assertThat(second.staffUpdated()).isZero();
    }

    @Test
    @DisplayName("Should repair missing hash and masked copies of a value that is already encrypted")
    void fillsMissingDerivedColumns() {
        String suffix = digits();
        Patient seeded = plaintextPatient(suffix);
        seeded.setCitizenId(protector.protect(PiiField.CITIZEN_ID, "079095" + suffix).ciphertext());
        patientRepository.save(seeded);
        String ciphertext = seeded.getCitizenId();

        backfill.run();

        Patient after = patientRepository.findById(seeded.getPatientId()).orElseThrow();
        assertThat(after.getCitizenId()).isEqualTo(ciphertext);
        assertThat(after.getCitizenIdHash()).isNotNull();
        assertThat(after.getCitizenIdMasked()).isEqualTo("079xxxxxx" + suffix.substring(3));
    }

    @Test
    @DisplayName("Should leave an absent optional value absent and mask a malformed value completely")
    void handlesAbsentAndMalformedValues() {
        String suffix = digits();
        Patient seeded = plaintextPatient(suffix);
        seeded.setCitizenId(null);
        seeded.setPhoneNumber("12345"); // wrong length
        patientRepository.save(seeded);

        backfill.run();

        Patient after = patientRepository.findById(seeded.getPatientId()).orElseThrow();
        assertThat(after.getCitizenId()).isNull();
        assertThat(after.getCitizenIdHash()).isNull();
        assertThat(after.getCitizenIdMasked()).isNull();
        assertThat(protector.reveal(after.getPhoneNumber())).isEqualTo("12345");
        assertThat(after.getPhoneNumberMasked()).isEqualTo("xxxxx");
    }

    @Test
    @DisplayName("Should fill the accent-free name column of rows created before it existed")
    void fillsNameSearchColumn() {
        Patient seeded = patientRepository.save(Patient.builder()
                .patientId("pat_" + digits()).fullName("Nguyễn Văn Đạt")
                .dateOfBirth(LocalDate.of(1995, 7, 4)).gender("MALE").phoneNumber("0905000000")
                .emergencyContactName("Sarah").emergencyContactPhone("0906000000").build());
        // A row inserted by SQL (seed data) never went through the entity
        jdbc.update("update patient set full_name_search = null where patient_id = ?", seeded.getPatientId());
        assertThat(patientRepository.findById(seeded.getPatientId()).orElseThrow().getFullNameSearch()).isNull();

        backfill.run();

        assertThat(patientRepository.findById(seeded.getPatientId()).orElseThrow().getFullNameSearch())
                .isEqualTo("nguyen van dat");
    }
}
