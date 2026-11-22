package com.hpms.service.encounter;

import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.enums.EncounterStatus;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import org.springframework.stereotype.Component;

import java.util.Optional;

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
 * </ul>
 */
@Component
public class EncounterAccessPolicy {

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

    private static boolean isExaminingDoctor(String staffId, ClinicalEncounter encounter) {
        return staffId != null && staffId.equals(encounter.getDoctor().getStaffId());
    }
}
