package com.hpms.service.encounter;

import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.Patient;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EncounterAccessPolicyTest {

    private static final Set<String> ACTIVE = Set.of("IN_PROGRESS", "AWAITING_LAB");

    private static final ClinicalEncounter ENCOUNTER = ClinicalEncounter.builder()
            .encounterId("PK-26-0001")
            .patient(Patient.builder().patientId("BN-26-0001").build())
            .doctor(MedicalStaff.builder().staffId("NV-26-0001").build())
            .build();

    @Mock private MedicalStaffRepository staffRepository;
    @Mock private ClinicalEncounterRepository encounterRepository;

    private EncounterAccessPolicy policy() {
        return new EncounterAccessPolicy(staffRepository, encounterRepository);
    }

    @Test
    @DisplayName("Only the examining doctor may sign off")
    void signOffIsForTheExaminingDoctor() {
        assertThat(policy().maySignOff("NV-26-0001", ENCOUNTER)).isTrue();
        assertThat(policy().maySignOff("NV-26-0002", ENCOUNTER)).isFalse();
        assertThat(policy().maySignOff(null, ENCOUNTER)).isFalse();
        verifyNoInteractions(encounterRepository);
    }

    @Test
    @DisplayName("The examining doctor may always manage addenda, without any other encounter")
    void examiningDoctorAlwaysMayManageAddenda() {
        assertThat(policy().mayManageAddenda("NV-26-0001", ENCOUNTER)).isTrue();
        verifyNoInteractions(encounterRepository);
    }

    @Test
    @DisplayName("Another doctor may manage addenda while treating the same patient, counting only active statuses")
    void treatingDoctorMayManageAddenda() {
        when(encounterRepository.existsActiveEncounter("BN-26-0001", "NV-26-0002", ACTIVE)).thenReturn(true);

        assertThat(policy().mayManageAddenda("NV-26-0002", ENCOUNTER)).isTrue();
        verify(encounterRepository).existsActiveEncounter("BN-26-0001", "NV-26-0002", ACTIVE);
    }

    @Test
    @DisplayName("A doctor who is not treating the patient may not manage addenda")
    void unrelatedDoctorMayNot() {
        when(encounterRepository.existsActiveEncounter("BN-26-0001", "NV-26-0003", ACTIVE)).thenReturn(false);

        assertThat(policy().mayManageAddenda("NV-26-0003", ENCOUNTER)).isFalse();
    }

    @Test
    @DisplayName("The staff code comes from the staff profile of the account")
    void staffIdOfAccount() {
        when(staffRepository.findStaffIdByAccountId("usr_1")).thenReturn(Optional.of("NV-26-0001"));
        when(staffRepository.findStaffIdByAccountId("usr_2")).thenReturn(Optional.empty());

        assertThat(policy().staffIdOf("usr_1")).contains("NV-26-0001");
        assertThat(policy().staffIdOf("usr_2")).isEmpty();
    }

    // ------------------------------------------------------------------
    // The examination: reading the draft and the health record, writing the draft
    // ------------------------------------------------------------------

    private static ClinicalEncounter encounter(String status, boolean locked, String doctorStaffId) {
        return ClinicalEncounter.builder().encounterId("PK-26-0009")
                .patient(Patient.builder().patientId("BN-26-0001").build())
                .doctor(doctorStaffId == null ? null : MedicalStaff.builder().staffId(doctorStaffId).build())
                .status(status).isLocked(locked).build();
    }

    @Test
    @DisplayName("The examining doctor reads the examination while the visit is in progress or awaiting results")
    void examiningDoctorReadsInProgressAndAwaitingLab() {
        assertThat(policy().mayReadExamination("NV-26-0001", encounter("IN_PROGRESS", false, "NV-26-0001"))).isTrue();
        assertThat(policy().mayReadExamination("NV-26-0001", encounter("AWAITING_LAB", false, "NV-26-0001"))).isTrue();
    }

    @Test
    @DisplayName("Nobody reads the examination of a visit that is waiting, completed or locked")
    void noReadOutsideTheExaminationStatuses() {
        assertThat(policy().mayReadExamination("NV-26-0001", encounter("WAITING", false, "NV-26-0001"))).isFalse();
        assertThat(policy().mayReadExamination("NV-26-0001", encounter("COMPLETED", true, "NV-26-0001"))).isFalse();
        assertThat(policy().mayReadExamination("NV-26-0001", encounter("IN_PROGRESS", true, "NV-26-0001"))).isFalse();
    }

    @Test
    @DisplayName("Only the doctor of the visit reads or writes; another doctor, nobody and a visit with no doctor are refused")
    void onlyTheDoctorOfTheVisit() {
        ClinicalEncounter inProgress = encounter("IN_PROGRESS", false, "NV-26-0001");

        assertThat(policy().mayReadExamination("NV-26-0002", inProgress)).isFalse();
        assertThat(policy().mayWriteExamination("NV-26-0002", inProgress)).isFalse();
        assertThat(policy().mayReadExamination(null, inProgress)).isFalse();
        assertThat(policy().mayWriteExamination(null, inProgress)).isFalse();
        ClinicalEncounter noDoctor = encounter("IN_PROGRESS", false, null);
        assertThat(policy().mayReadExamination("NV-26-0001", noDoctor)).isFalse();
        assertThat(policy().mayWriteExamination("NV-26-0001", noDoctor)).isFalse();
        verifyNoInteractions(encounterRepository);
    }

    @Test
    @DisplayName("The doctor writes the examination only while the visit is in progress: not awaiting results, not locked")
    void writeOnlyWhileInProgress() {
        assertThat(policy().mayWriteExamination("NV-26-0001", encounter("IN_PROGRESS", false, "NV-26-0001"))).isTrue();
        assertThat(policy().mayWriteExamination("NV-26-0001", encounter("AWAITING_LAB", false, "NV-26-0001"))).isFalse();
        assertThat(policy().mayWriteExamination("NV-26-0001", encounter("WAITING", false, "NV-26-0001"))).isFalse();
        assertThat(policy().mayWriteExamination("NV-26-0001", encounter("COMPLETED", true, "NV-26-0001"))).isFalse();
        assertThat(policy().mayWriteExamination("NV-26-0001", encounter("IN_PROGRESS", true, "NV-26-0001"))).isFalse();
    }

    @Test
    @DisplayName("The doctor who signed a visit reads it afterwards, read only; nobody else and no other status")
    void signedExaminationIsReadByItsDoctor() {
        assertThat(policy().mayReadSignedExamination("NV-26-0001", encounter("COMPLETED", true, "NV-26-0001"))).isTrue();
        assertThat(policy().mayReadSignedExamination("NV-26-0002", encounter("COMPLETED", true, "NV-26-0001"))).isFalse();
        assertThat(policy().mayReadSignedExamination(null, encounter("COMPLETED", true, "NV-26-0001"))).isFalse();
        assertThat(policy().mayReadSignedExamination("NV-26-0001", encounter("IN_PROGRESS", false, "NV-26-0001"))).isFalse();
        assertThat(policy().mayReadSignedExamination("NV-26-0001", encounter("COMPLETED", true, null))).isFalse();
        // reading a signed visit never lets the doctor write it
        assertThat(policy().mayWriteExamination("NV-26-0001", encounter("COMPLETED", true, "NV-26-0001"))).isFalse();
    }
}
