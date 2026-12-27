package com.hpms.service.paraclinical;

import com.hpms.dto.request.paraclinical.CreateParaclinicalServiceRequest;
import com.hpms.dto.request.paraclinical.UpdateParaclinicalServiceRequest;
import com.hpms.dto.response.paraclinical.AdminParaclinicalServiceResponse;

import java.util.List;

/** Administrative management of the hospital paraclinical (CLS) service catalog (UC-DEPT-03). */
public interface ParaclinicalServiceAdminService {

    record Filter(boolean activeOnly, String serviceType, String query) {
    }

    List<AdminParaclinicalServiceResponse> listServices(Filter filter);

    AdminParaclinicalServiceResponse createService(CreateParaclinicalServiceRequest request, String actorUserId);

    AdminParaclinicalServiceResponse updateService(String serviceCode, UpdateParaclinicalServiceRequest request,
                                                   String actorUserId);
}
