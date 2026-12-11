package com.hpms.dto.request.inpatient;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AdmitPatientRequestTest {

    private static final String VALID_DIAGNOSIS = "Viêm phổi cộng đồng";

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private Set<ConstraintViolation<AdmitPatientRequest>> check(String department, String doctor, String diagnosis,
                                                                String icd10Code) {
        return validator.validate(new AdmitPatientRequest(department, doctor, diagnosis, icd10Code));
    }

    @Test
    @DisplayName("A department, a doctor, a diagnosis of 5 to 500 characters and an ICD-10 code are valid")
    void acceptsAValidRequest() {
        assertThat(check("DEP_INPATIENT", "NV-26-0005", VALID_DIAGNOSIS, "J18")).isEmpty();
        assertThat(check("DEP_INPATIENT", "NV-26-0005", "x".repeat(5), "J18")).isEmpty();
        assertThat(check("DEP_INPATIENT", "NV-26-0005", "x".repeat(500), "J18")).isEmpty();
    }

    @Test
    @DisplayName("The diagnosis is checked after its edges are trimmed: padding does not make it long enough")
    void diagnosisLengthIsCountedWithoutThePadding() {
        assertThat(check("DEP_INPATIENT", "NV-26-0005", "  abcd  ", "J18")).isNotEmpty();
        assertThat(check("DEP_INPATIENT", "NV-26-0005", "  abcde  ", "J18")).isEmpty();
        assertThat(check("DEP_INPATIENT", "NV-26-0005", "  " + "x".repeat(500) + "  ", "J18")).isEmpty();
    }

    @Test
    @DisplayName("A diagnosis of 4 or of 501 characters is refused, and so is one that is empty or only spaces")
    void diagnosisOutOfBounds() {
        assertThat(check("DEP_INPATIENT", "NV-26-0005", "x".repeat(4), "J18")).isNotEmpty();
        assertThat(check("DEP_INPATIENT", "NV-26-0005", "x".repeat(501), "J18")).isNotEmpty();
        for (String empty : new String[]{null, "", "      "}) {
            assertThat(check("DEP_INPATIENT", "NV-26-0005", empty, "J18")).isNotEmpty();
        }
    }

    @Test
    @DisplayName("Each of the department, the doctor and the ICD-10 code is required")
    void everyIdentifierIsRequired() {
        for (String missing : new String[]{null, "", "   "}) {
            assertThat(check(missing, "NV-26-0005", VALID_DIAGNOSIS, "J18")).isNotEmpty();
            assertThat(check("DEP_INPATIENT", missing, VALID_DIAGNOSIS, "J18")).isNotEmpty();
            assertThat(check("DEP_INPATIENT", "NV-26-0005", VALID_DIAGNOSIS, missing)).isNotEmpty();
        }
    }

    @Test
    @DisplayName("Identifiers longer than their columns are refused")
    void identifiersAreBounded() {
        assertThat(check("d".repeat(51), "NV-26-0005", VALID_DIAGNOSIS, "J18")).isNotEmpty();
        assertThat(check("DEP_INPATIENT", "n".repeat(51), VALID_DIAGNOSIS, "J18")).isNotEmpty();
        assertThat(check("DEP_INPATIENT", "NV-26-0005", VALID_DIAGNOSIS, "J".repeat(21))).isNotEmpty();
    }

    @Test
    @DisplayName("The edges of every text are trimmed")
    void edgesAreTrimmed() {
        AdmitPatientRequest request = new AdmitPatientRequest(" DEP_INPATIENT ", " NV-26-0005 ",
                "  " + VALID_DIAGNOSIS + "  ", " J18 ");

        assertThat(request.treatmentDepartmentCode()).isEqualTo("DEP_INPATIENT");
        assertThat(request.attendingDoctorId()).isEqualTo("NV-26-0005");
        assertThat(request.admissionDiagnosis()).isEqualTo(VALID_DIAGNOSIS);
        assertThat(request.icd10Code()).isEqualTo("J18");
    }
}
