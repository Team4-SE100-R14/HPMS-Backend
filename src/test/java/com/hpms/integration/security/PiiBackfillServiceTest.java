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
    @DisplayName("Should encrypt plaintext patient rows and fill their blind indexes")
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
        assertThat(protector.maskedView(PiiField.CITIZEN_ID, after.getCitizenId()))
                .isEqualTo(citizenId.substring(0, 3) + "xxxxxx" + citizenId.substring(9));
        assertThat(protector.maskedView(PiiField.PHONE_NUMBER, after.getPhoneNumber()))
                .isEqualTo(phone.substring(0, 3) + "xxxx" + phone.substring(7));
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
        assertThat(protector.maskedView(PiiField.CITIZEN_ID, after.getCitizenId()))
                .isEqualTo("001xxxxxx" + suffix.substring(3));
        assertThat(protector.maskedView(PiiField.PHONE_NUMBER, after.getPhoneNumber()))
                .isEqualTo("090xxxx" + suffix.substring(3));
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
    @DisplayName("Should repair the missing hash of a value that is already encrypted")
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
        assertThat(protector.maskedView(PiiField.CITIZEN_ID, after.getCitizenId()))
                .isEqualTo("079xxxxxx" + suffix.substring(3));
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
        assertThat(protector.reveal(after.getPhoneNumber())).isEqualTo("12345");
        assertThat(protector.maskedView(PiiField.PHONE_NUMBER, after.getPhoneNumber())).isEqualTo("xxxxx");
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

    @Test
    @DisplayName("Should encrypt addresses that were written in the clear, in both tables, and only once")
    void encryptsPlaintextAddresses() {
        // Everything else is already protected, so the address is the only thing the backfill has to fix
        String phone = "0905" + digits();
        var protectedPhone = protector.protect(PiiField.PHONE_NUMBER, phone);
        String emergency = protector.protect(PiiField.EMERGENCY_CONTACT_PHONE, "0906" + digits()).ciphertext();
        Patient patient = patientRepository.save(Patient.builder()
                .patientId("pat_" + digits()).fullName("Seed Patient").dateOfBirth(LocalDate.of(1995, 7, 4))
                .gender("MALE").phoneNumber(protectedPhone.ciphertext()).phoneNumberHash(protectedPhone.hash())
                .emergencyContactName("Sarah").emergencyContactPhone(emergency).address("placeholder").build());
        var staffPhone = protector.protect(PiiField.PHONE_NUMBER, "0902" + digits());
        MedicalStaff staff = staffRepository.save(MedicalStaff.builder()
                .staffId("stf_" + digits() + UUID.randomUUID()).fullName("Seed Doctor")
                .dateOfBirth(LocalDate.of(1982, 8, 20)).gender("MALE").phoneNumber(staffPhone.ciphertext())
                .phoneNumberHash(staffPhone.hash()).address("placeholder").role("DOCTOR").build());
        // The way seed SQL writes them: straight into the column, bypassing the entity
        jdbc.update("UPDATE patient SET address = ? WHERE patient_id = ?", "24 Riverside Avenue", patient.getPatientId());
        jdbc.update("UPDATE medical_staff SET address = ? WHERE staff_id = ?", "45 Clinical Way", staff.getStaffId());

        PiiBackfillService.Result first = backfill.run();

        String storedPatient = jdbc.queryForObject("SELECT address FROM patient WHERE patient_id = ?", String.class,
                patient.getPatientId());
        String storedStaff = jdbc.queryForObject("SELECT address FROM medical_staff WHERE staff_id = ?", String.class,
                staff.getStaffId());
        assertThat(first.addressesUpdated()).isEqualTo(2);
        assertThat(storedPatient).isNotEqualTo("24 Riverside Avenue");
        assertThat(storedStaff).isNotEqualTo("45 Clinical Way");
        assertThat(protector.reveal(storedPatient)).isEqualTo("24 Riverside Avenue");
        assertThat(protector.reveal(storedStaff)).isEqualTo("45 Clinical Way");
        // the entities still read the plaintext
        assertThat(patientRepository.findById(patient.getPatientId()).orElseThrow().getAddress())
                .isEqualTo("24 Riverside Avenue");
        assertThat(staffRepository.findById(staff.getStaffId()).orElseThrow().getAddress()).isEqualTo("45 Clinical Way");

        assertThat(backfill.run().addressesUpdated()).isZero();
        assertThat(jdbc.queryForObject("SELECT address FROM patient WHERE patient_id = ?", String.class,
                patient.getPatientId())).isEqualTo(storedPatient);
    }

    @Test
    @DisplayName("Saving an entity should always encrypt its address")
    void entitiesNeverStoreAnAddressInTheClear() {
        Patient patient = patientRepository.save(Patient.builder()
                .patientId("pat_" + digits()).fullName("Seed Patient").dateOfBirth(LocalDate.of(1995, 7, 4))
                .gender("MALE").phoneNumber("0905000000").address("12 Secret Street")
                .emergencyContactName("Sarah").emergencyContactPhone("0906000000").build());

        String stored = jdbc.queryForObject("SELECT address FROM patient WHERE patient_id = ?", String.class,
                patient.getPatientId());

        assertThat(stored).doesNotContain("Secret");
        assertThat(protector.reveal(stored)).isEqualTo("12 Secret Street");
    }
}
