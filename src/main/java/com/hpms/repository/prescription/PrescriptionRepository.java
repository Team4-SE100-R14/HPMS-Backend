package com.hpms.repository.prescription;

import com.hpms.entity.prescription.Prescription;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PrescriptionRepository extends JpaRepository<Prescription, String> {
}
