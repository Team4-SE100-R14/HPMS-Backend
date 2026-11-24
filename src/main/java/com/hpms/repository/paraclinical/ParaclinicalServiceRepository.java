package com.hpms.repository.paraclinical;

import com.hpms.entity.paraclinical.ParaclinicalService;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface ParaclinicalServiceRepository extends JpaRepository<ParaclinicalService, String> {

    /** The catalog a doctor chooses from, grouped by kind. */
    List<ParaclinicalService> findByIsActiveTrueOrderByServiceTypeAscServiceNameAsc();

    /** Those of the given codes that exist and are still in use. */
    List<ParaclinicalService> findByServiceCodeInAndIsActiveTrue(Collection<String> serviceCodes);
}
