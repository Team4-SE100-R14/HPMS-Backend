package com.hpms.integration.patient;

import com.hpms.converter.PiiStringConverter;
import com.hpms.repository.patient.MedicalHistoryRepository;
import com.hpms.repository.patient.MedicalHistoryRow;
import com.hpms.service.security.pii.PiiCipher;
import com.hpms.service.security.pii.impl.AesGcmPiiCipher;
import com.hpms.support.TestContainers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The medical history a doctor reads, against a real PostgreSQL and the migrated schema: which record it belongs to
 * and the order it comes in. A JPA slice (no web, no Redis): each test rolls back.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({PiiStringConverter.class, MedicalHistoryRepositoryTest.CipherConfig.class})
class MedicalHistoryRepositoryTest {

    @TestConfiguration
    static class CipherConfig {
        @Bean
        PiiCipher piiCipher() {
            return new AesGcmPiiCipher(new byte[32]);
        }
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        var postgres = TestContainers.postgres();
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired private MedicalHistoryRepository histories;
    @Autowired private JdbcTemplate jdbc;

    private void patientWithRecord(String patientId, String recordId) {
        jdbc.update("INSERT INTO patient (patient_id, full_name, date_of_birth, gender, phone_number, "
                + "phone_number_hash, emergency_contact_name, emergency_contact_phone) "
                + "VALUES (?, 'Bệnh nhân', DATE '1985-08-15', 'MALE', '0900000000', ?, 'Người thân', '0900000009')",
                patientId, "hash-" + patientId);
        jdbc.update("INSERT INTO health_record (record_id, patient_id) VALUES (?, ?)", recordId, patientId);
    }

    private void condition(String id, String recordId, String name, LocalDate diagnosed, String description,
                           String status) {
        jdbc.update("INSERT INTO medical_history (history_id, record_id, condition_name, diagnosis_date, "
                + "description, status) VALUES (?, ?, ?, ?, ?, ?)",
                id, recordId, name, java.sql.Date.valueOf(diagnosed), description, status);
    }

    @Test
    @DisplayName("The conditions still going on come first, then the others, the most recently diagnosed first")
    void ongoingFirstThenMostRecent() {
        patientWithRecord("BN-26-0001", "HSSK-26-0001");
        condition("MH-1", "HSSK-26-0001", "Viêm ruột thừa", LocalDate.of(2019, 7, 9), null, "TREATED");
        condition("MH-2", "HSSK-26-0001", "Đái tháo đường type 2", LocalDate.of(2024, 5, 2), "Dùng metformin", "ONGOING");
        condition("MH-3", "HSSK-26-0001", "Gãy xương cẳng tay", LocalDate.of(2023, 1, 20), null, "PAST");
        condition("MH-4", "HSSK-26-0001", "Tăng huyết áp", LocalDate.of(2021, 3, 3), null, "ONGOING");

        List<MedicalHistoryRow> rows = histories.findRowsByRecordId("HSSK-26-0001");

        assertThat(rows).extracting(MedicalHistoryRow::conditionName).containsExactly(
                "Đái tháo đường type 2", "Tăng huyết áp", "Gãy xương cẳng tay", "Viêm ruột thừa");
        assertThat(rows.get(0).status()).isEqualTo("ONGOING");
        assertThat(rows.get(0).diagnosisDate()).isEqualTo(LocalDate.of(2024, 5, 2));
        assertThat(rows.get(0).description()).isEqualTo("Dùng metformin");
        assertThat(rows.get(3).description()).isNull();
    }

    @Test
    @DisplayName("Only the conditions of the record asked for are read, and a record with none gives an empty list")
    void onlyOfTheRecordAskedFor() {
        patientWithRecord("BN-26-0001", "HSSK-26-0001");
        patientWithRecord("BN-26-0002", "HSSK-26-0002");
        condition("MH-1", "HSSK-26-0001", "Hen phế quản", LocalDate.of(2020, 2, 2), null, "ONGOING");
        condition("MH-2", "HSSK-26-0002", "Viêm gan B", LocalDate.of(2018, 4, 4), null, "ONGOING");

        assertThat(histories.findRowsByRecordId("HSSK-26-0001")).extracting(MedicalHistoryRow::conditionName)
                .containsExactly("Hen phế quản");
        assertThat(histories.findRowsByRecordId("HSSK-26-0003")).isEmpty();
    }
}
