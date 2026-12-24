package com.hpms.service.department.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.request.department.CreateBedRequest;
import com.hpms.dto.response.department.AdminBedResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.inpatient.Bed;
import com.hpms.enums.BedStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.DepartmentErrorCode;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.inpatient.BedRepository;
import com.hpms.service.department.AdminBedService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Service
public class AdminBedServiceImpl implements AdminBedService {

    private final BedRepository bedRepository;
    private final DepartmentRepository departmentRepository;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final TransactionTemplate writeTransaction;

    public AdminBedServiceImpl(BedRepository bedRepository,
                               DepartmentRepository departmentRepository,
                               AccountAuditRecorder audit,
                               Clock clock,
                               PlatformTransactionManager transactionManager) {
        this.bedRepository = bedRepository;
        this.departmentRepository = departmentRepository;
        this.audit = audit;
        this.clock = clock;
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.writeTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public List<AdminBedResponse> listBeds(String departmentCode) {
        if (departmentCode != null && !departmentCode.isBlank()) {
            String normalized = departmentCode.strip();
            if (!departmentRepository.existsById(normalized)) {
                throw new AppException(DepartmentErrorCode.DEPARTMENT_NOT_FOUND);
            }
            return bedRepository.findByDepartmentCodeWithDepartment(normalized)
                    .stream()
                    .map(AdminBedServiceImpl::toResponse)
                    .toList();
        }
        return bedRepository.findAllWithDepartment()
                .stream()
                .map(AdminBedServiceImpl::toResponse)
                .toList();
    }

    @Override
    public AdminBedResponse createBed(CreateBedRequest request, String actorId) {
        String bedId = request.bedId().strip();
        String roomNumber = request.roomNumber().strip();
        String departmentCode = request.departmentCode().strip();

        Department department = departmentRepository.findById(departmentCode)
                .orElseThrow(() -> new AppException(DepartmentErrorCode.DEPARTMENT_NOT_FOUND));

        if (!Boolean.TRUE.equals(department.getIsActive())) {
            audit.recordRefusal(actorId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_BED_BOARD, bedId,
                    AuditJson.object()
                            .put("departmentCode", departmentCode)
                            .put("reason", DepartmentErrorCode.BED_DEPARTMENT_INACTIVE.code())
                            .build());
            throw new AppException(DepartmentErrorCode.BED_DEPARTMENT_INACTIVE);
        }

        if (!Boolean.TRUE.equals(department.getHasBeds())) {
            audit.recordRefusal(actorId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_BED_BOARD, bedId,
                    AuditJson.object()
                            .put("departmentCode", departmentCode)
                            .put("reason", DepartmentErrorCode.BED_DEPARTMENT_DOES_NOT_ALLOW_BEDS.code())
                            .build());
            throw new AppException(DepartmentErrorCode.BED_DEPARTMENT_DOES_NOT_ALLOW_BEDS);
        }

        if (bedRepository.existsById(bedId)) {
            audit.recordRefusal(actorId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_BED_BOARD, bedId,
                    AuditJson.object()
                            .put("departmentCode", departmentCode)
                            .put("reason", DepartmentErrorCode.BED_ID_EXISTS.code())
                            .build());
            throw new AppException(DepartmentErrorCode.BED_ID_EXISTS);
        }

        Instant now = clock.instant();
        Bed saved = writeTransaction.execute(status -> {
            Bed entity = bedRepository.save(Bed.builder()
                    .bedId(bedId)
                    .roomNumber(roomNumber)
                    .department(department)
                    .bedStatus(BedStatus.AVAILABLE.name())
                    .createdAt(now)
                    .updatedAt(now)
                    .build());

            audit.record(actorId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_BED_BOARD, entity.getBedId(),
                    AuditJson.object()
                            .put("departmentCode", department.getDepartmentCode())
                            .put("roomNumber", entity.getRoomNumber())
                            .put("bedStatus", entity.getBedStatus())
                            .build());
            return entity;
        });

        return toResponse(saved);
    }

    private static AdminBedResponse toResponse(Bed bed) {
        return new AdminBedResponse(
                bed.getBedId(),
                bed.getRoomNumber(),
                bed.getDepartment().getDepartmentCode(),
                bed.getDepartment().getDepartmentName(),
                bed.getBedStatus(),
                bed.getCreatedAt(),
                bed.getUpdatedAt()
        );
    }
}
