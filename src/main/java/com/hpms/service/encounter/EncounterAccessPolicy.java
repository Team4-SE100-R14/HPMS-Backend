package com.hpms.service.encounter;

import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.enums.EncounterStatus;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;

/**
 * Who may act on an encounter. The one place to change when the rules grow.
 *
 * <ul>
 *   <li><b>Sign-off</b>: only the examining doctor of the encounter.</li>
 *   <li><b>Paraclinical orders</b> (order, read results): the examining doctor of the encounter.</li>
 *   <li><b>Addenda</b> (add and list): the examining doctor, always, so someone can still correct a record when
 *       nobody else has access; or another doctor who is treating the same patient right now, that is who has an
 *       unlocked encounter of that patient in progress or awaiting lab results. That access ends as soon as the
 *       doctor signs off their own encounter. A patient who is only waiting does not count.</li>
 *   <li><b>Reading the examination</b> (the draft, the health record of the patient): the examining doctor, while the
 *       encounter is in progress or awaiting lab results and is not locked.</li>
 *   <li><b>Reading a signed examination</b>: the doctor of the encounter, read only.</li>
 *   <li><b>Writing the examination</b> (symptoms, diagnoses): the examining doctor, while the encounter is in
 *       progress and not locked.</li>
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
