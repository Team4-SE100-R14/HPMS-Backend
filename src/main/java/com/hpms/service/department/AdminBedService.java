package com.hpms.service.department;

import com.hpms.dto.request.department.CreateBedRequest;
import com.hpms.dto.response.department.AdminBedResponse;

import java.util.List;

/**
 * Administrative management of hospital beds per department.
 */
public interface AdminBedService {

    List<AdminBedResponse> listBeds(String departmentCode);

    AdminBedResponse createBed(CreateBedRequest request, String actorId);
}
