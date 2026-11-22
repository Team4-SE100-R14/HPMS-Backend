package com.hpms.service.paraclinical;

import com.hpms.enums.Role;
import com.hpms.repository.auth.MedicalStaffRepository;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Who may work on paraclinical results. Intake, results and files belong to paraclinical technicians only
 * (REQ-PARAC-02..04); doctors read results and never change them. The one place to change when the rules grow, for
 * example to tie a technician to the department of the service.
 */
@Component
public class ParaclinicalAccessPolicy {

    private final MedicalStaffRepository staffRepository;

    public ParaclinicalAccessPolicy(MedicalStaffRepository staffRepository) {
        this.staffRepository = staffRepository;
    }

    /** Staff code of the signed-in account when it is a paraclinical technician; empty for any other account. */
    public Optional<String> technicianStaffId(String userId) {
        return staffRepository.findRoleByAccountId(userId)
                .filter(Role.PARACLINICAL_TECHNICIAN.name()::equals)
                .flatMap(role -> staffRepository.findStaffIdByAccountId(userId));
    }

    /** Whether the signed-in account belongs to a doctor. */
    public boolean isDoctor(String userId) {
        return staffRepository.findRoleByAccountId(userId).filter(Role.DOCTOR.name()::equals).isPresent();
    }
}
