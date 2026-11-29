package com.hpms.service.encounter;

import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.enums.EncounterStatus;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;

/**
 * Clinical Encounter Access Control Policy:
 * Central business rules governing medical access and mutations on patient encounters:
 *
 * <ul>
 *   <li><b>Sign-off (Ký duyệt bệnh án)</b>: Only the examining doctor directly assigned to the encounter.</li>
 *   <li><b>Paraclinical orders & results (Chỉ định & Đọc kết quả cận lâm sàng)</b>: The examining doctor of the encounter.</li>
 *   <li><b>Addenda (Ghi phụ lục bệnh án)</b>: The examining doctor, or another doctor actively treating the same
 *       patient in an open visit.</li>
 *   <li><b>Read examination draft & health record (Đọc hồ sơ bệnh án)</b>: The examining doctor while the encounter
 *       is {@code IN_PROGRESS} or {@code AWAITING_LAB} and unlocked.</li>
 *   <li><b>Read signed examination (Đọc bệnh án đã hoàn tất)</b>: The doctor who signed off the encounter (read-only).</li>
 *   <li><b>Write examination notes (Ghi/sửa thông tin khám)</b>: The examining doctor while the visit is
 *       in {@code IN_PROGRESS} status and unlocked (UC-EXAM-02).</li>
 * </ul>
 */
@Component
public class EncounterAccessPolicy {

    /** The statuses in which the doctor of an encounter reads its examination. */
    public static final Set<String> READABLE_STATUSES = Set.of(
            EncounterStatus.IN_PROGRESS.name(), EncounterStatus.AWAITING_LAB.name());

    private final MedicalStaffRepository medicalStaffRepository;
    private final ClinicalEncounterRepository encounterRepository;

    public EncounterAccessPolicy(MedicalStaffRepository medicalStaffRepository,
                                 ClinicalEncounterRepository encounterRepository) {
        this.medicalStaffRepository = medicalStaffRepository;
        this.encounterRepository = encounterRepository;
    }

    /** Staff code of the signed-in account; empty for an account without a staff profile. */
    public Optional<String> staffIdOf(String userId) {
        return medicalStaffRepository.findStaffIdByAccountId(userId);
    }

    public boolean maySignOff(String staffId, ClinicalEncounter encounter) {
        return isExaminingDoctor(staffId, encounter);
    }

    /** Ordering paraclinical services and reading their results: the examining doctor of the encounter. */
    public boolean mayHandleParaclinical(String staffId, ClinicalEncounter encounter) {
        return isExaminingDoctor(staffId, encounter);
    }

    public boolean mayManageAddenda(String staffId, ClinicalEncounter encounter) {
        if (staffId == null) {
            return false;
        }
        return isExaminingDoctor(staffId, encounter)
                || encounterRepository.existsActiveEncounter(
                        encounter.getPatient().getPatientId(), staffId, EncounterStatus.activeNames());
    }

    /** Reads the draft and the health record: the doctor of the encounter, in progress or awaiting results, not locked. */
    public boolean mayReadExamination(String staffId, ClinicalEncounter encounter) {
        return isDoctorOf(staffId, encounter)
                && !Boolean.TRUE.equals(encounter.getIsLocked())
                && READABLE_STATUSES.contains(encounter.getStatus());
    }

    /** Prescribing: the doctor of the encounter, while it is in progress and not locked. */
    public boolean mayPrescribe(String staffId, ClinicalEncounter encounter) {
        return mayWriteExamination(staffId, encounter);
    }

    /** Whether the caller is the doctor the encounter belongs to, whatever its status. */
    public boolean isDoctorOfEncounter(String staffId, ClinicalEncounter encounter) {
        return isDoctorOf(staffId, encounter);
    }

    /** Reads a signed encounter: the doctor who signed it, for as long as it is kept; never to change it. */
    public boolean mayReadSignedExamination(String staffId, ClinicalEncounter encounter) {
        return isDoctorOf(staffId, encounter)
                && Boolean.TRUE.equals(encounter.getIsLocked())
                && EncounterStatus.COMPLETED.is(encounter.getStatus());
    }

    /** Writes the draft: the doctor of the encounter, while it is in progress and not locked. */
    public boolean mayWriteExamination(String staffId, ClinicalEncounter encounter) {
        return isDoctorOf(staffId, encounter)
                && !Boolean.TRUE.equals(encounter.getIsLocked())
                && EncounterStatus.IN_PROGRESS.is(encounter.getStatus());
    }

    /** Null-safe: a waiting encounter has no doctor yet. */
    private static boolean isDoctorOf(String staffId, ClinicalEncounter encounter) {
        return staffId != null && encounter.getDoctor() != null && staffId.equals(encounter.getDoctor().getStaffId());
    }

    private static boolean isExaminingDoctor(String staffId, ClinicalEncounter encounter) {
        return staffId != null && staffId.equals(encounter.getDoctor().getStaffId());
    }
}
