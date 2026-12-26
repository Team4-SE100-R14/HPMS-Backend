package com.hpms.service.department;

import com.hpms.dto.request.department.CreateBedRequest;
import com.hpms.dto.response.department.AdminBedResponse;
import com.hpms.dto.response.department.BulkBedImportResponse;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * Administrative management of hospital beds per department.
 */
public interface AdminBedService {

    List<AdminBedResponse> listBeds(String departmentCode);

    AdminBedResponse createBed(CreateBedRequest request, String actorId);

    BulkBedImportResponse importBeds(String departmentCode, MultipartFile file, String actorId);

    byte[] generateImportTemplate();
}
