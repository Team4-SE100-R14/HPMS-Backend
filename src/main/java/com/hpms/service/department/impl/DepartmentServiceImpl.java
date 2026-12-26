package com.hpms.service.department.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.request.department.CreateDepartmentRequest;
import com.hpms.dto.request.department.UpdateDepartmentRequest;
import com.hpms.dto.response.department.DepartmentResponse;
import com.hpms.entity.auth.Department;
import com.hpms.enums.DepartmentType;
import com.hpms.exception.AppException;
import com.hpms.exception.DepartmentErrorCode;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.service.department.DepartmentService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
public class DepartmentServiceImpl implements DepartmentService {

    private final DepartmentRepository departmentRepository;
    private final AccountAuditRecorder audit;
    private final TransactionTemplate writeTransaction;

    public DepartmentServiceImpl(DepartmentRepository departmentRepository,
                                 AccountAuditRecorder audit,
                                 PlatformTransactionManager transactionManager) {
        this.departmentRepository = departmentRepository;
        this.audit = audit;
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.writeTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public List<DepartmentResponse> listDepartments(Filter filter) {
        String normalizedType = null;
        if (filter.departmentType() != null && !filter.departmentType().isBlank()) {
            if (!DepartmentType.isValid(filter.departmentType())) {
                throw new AppException(DepartmentErrorCode.DEPARTMENT_TYPE_INVALID);
            }
            normalizedType = DepartmentType.normalize(filter.departmentType());
        }
        String queryLower = filter.query() == null || filter.query().isBlank()
                ? null : filter.query().strip().toLowerCase(Locale.ROOT);
        String typeFilter = normalizedType;

        return departmentRepository.findAllByOrderByDepartmentNameAscDepartmentCodeAsc().stream()
                .filter(d -> !Boolean.TRUE.equals(filter.activeOnly()) || Boolean.TRUE.equals(d.getIsActive()))
                .filter(d -> filter.hasBeds() == null || filter.hasBeds().equals(Boolean.TRUE.equals(d.getHasBeds())))
                .filter(d -> typeFilter == null || typeFilter.equalsIgnoreCase(d.getDepartmentType()))
                .filter(d -> queryLower == null
                        || d.getDepartmentCode().toLowerCase(Locale.ROOT).contains(queryLower)
                        || d.getDepartmentName().toLowerCase(Locale.ROOT).contains(queryLower))
                .map(this::toResponse)
                .toList();
    }

    @Override
    public DepartmentResponse getDepartment(String departmentCode) {
        Department department = requireDepartment(departmentCode);
        return toResponse(department);
    }

    @Override
    public DepartmentResponse createDepartment(CreateDepartmentRequest request, String actorId) {
        String code = request.departmentCode().strip().toUpperCase(Locale.ROOT);
        String name = request.departmentName().strip();
        if (!DepartmentType.isValid(request.departmentType())) {
            throw new AppException(DepartmentErrorCode.DEPARTMENT_TYPE_INVALID);
        }
        String type = DepartmentType.normalize(request.departmentType());

        if (departmentRepository.existsById(code)) {
            audit.recordRefusal(actorId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_DEPARTMENT, code,
                    AuditJson.object()
                            .put("reason", DepartmentErrorCode.DEPARTMENT_CODE_EXISTS.code())
                            .put("reasonMessage", DepartmentErrorCode.DEPARTMENT_CODE_EXISTS.message())
                            .build());
            throw new AppException(DepartmentErrorCode.DEPARTMENT_CODE_EXISTS);
        }

        boolean hasBeds = Boolean.TRUE.equals(request.hasBeds());
        boolean isActive = request.isActive() == null || request.isActive();

        Department saved = writeTransaction.execute(status -> {
            Department entity = departmentRepository.save(Department.builder()
                    .departmentCode(code)
                    .departmentName(name)
                    .departmentType(type)
                    .hasBeds(hasBeds)
                    .isActive(isActive)
                    .build());

            audit.record(actorId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_DEPARTMENT, entity.getDepartmentCode(),
                    AuditJson.object()
                            .put("departmentName", entity.getDepartmentName())
                            .put("departmentType", entity.getDepartmentType())
                            .put("hasBeds", String.valueOf(entity.getHasBeds()))
                            .put("isActive", String.valueOf(entity.getIsActive()))
                            .build());
            return entity;
        });

        return new DepartmentResponse(
                saved.getDepartmentCode(),
                saved.getDepartmentName(),
                saved.getDepartmentType(),
                Boolean.TRUE.equals(saved.getHasBeds()),
                Boolean.TRUE.equals(saved.getIsActive()),
                0L,
                0L
        );
    }

    @Override
    public DepartmentResponse updateDepartment(String departmentCode, UpdateDepartmentRequest request, String actorId) {
        Department department = requireDepartment(departmentCode);
        String code = department.getDepartmentCode();

        String newName = department.getDepartmentName();
        if (request.departmentName() != null) {
            if (request.departmentName().isBlank()) {
                throw new AppException(SystemErrorCode.INVALID_PARAMETER, "Tên khoa/phòng không được để trống");
            }
            newName = request.departmentName().strip();
        }

        String newType = department.getDepartmentType();
        if (request.departmentType() != null) {
            if (!DepartmentType.isValid(request.departmentType())) {
                throw new AppException(DepartmentErrorCode.DEPARTMENT_TYPE_INVALID);
            }
            newType = DepartmentType.normalize(request.departmentType());
        }

        boolean oldHasBeds = Boolean.TRUE.equals(department.getHasBeds());
        boolean newHasBeds = request.hasBeds() != null ? request.hasBeds() : oldHasBeds;

        boolean oldActive = Boolean.TRUE.equals(department.getIsActive());
        boolean newActive = request.isActive() != null ? request.isActive() : oldActive;

        // Guard: disabling bed support while beds or open inpatient records still exist
        if (oldHasBeds && !newHasBeds) {
            long bedCount = departmentRepository.countBeds(code);
            long openInpatients = departmentRepository.countOpenInpatientRecords(code);
            if (bedCount > 0 || openInpatients > 0) {
                audit.recordRefusal(actorId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_DEPARTMENT, code,
                        AuditJson.object()
                                .put("reason", DepartmentErrorCode.DEPARTMENT_DISABLE_BEDS_HAS_EXISTING_BEDS.code())
                                .put("reasonMessage", DepartmentErrorCode.DEPARTMENT_DISABLE_BEDS_HAS_EXISTING_BEDS.message())
                                .put("bedCount", String.valueOf(bedCount))
                                .put("openInpatientCount", String.valueOf(openInpatients))
                                .build());
                throw new AppException(DepartmentErrorCode.DEPARTMENT_DISABLE_BEDS_HAS_EXISTING_BEDS);
            }
        }

        // Guard: deactivating a department with active operations
        if (oldActive && !newActive) {
            long occupiedBeds = departmentRepository.countOccupiedBeds(code);
            long openInpatients = departmentRepository.countOpenInpatientRecords(code);
            long openEncounters = departmentRepository.countOpenEncounters(code);
            if (occupiedBeds > 0 || openInpatients > 0 || openEncounters > 0) {
                audit.recordRefusal(actorId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_DEPARTMENT, code,
                        AuditJson.object()
                                .put("reason", DepartmentErrorCode.DEPARTMENT_DEACTIVATE_HAS_ACTIVE_OPERATIONS.code())
                                .put("reasonMessage", DepartmentErrorCode.DEPARTMENT_DEACTIVATE_HAS_ACTIVE_OPERATIONS.message())
                                .put("occupiedBeds", String.valueOf(occupiedBeds))
                                .put("openInpatients", String.valueOf(openInpatients))
                                .put("openEncounters", String.valueOf(openEncounters))
                                .build());
                throw new AppException(DepartmentErrorCode.DEPARTMENT_DEACTIVATE_HAS_ACTIVE_OPERATIONS);
            }
        }

        String oldName = department.getDepartmentName();
        String oldType = department.getDepartmentType();
        String finalName = newName;
        String finalType = newType;

        Department saved = writeTransaction.execute(status -> {
            department.setDepartmentName(finalName);
            department.setDepartmentType(finalType);
            department.setHasBeds(newHasBeds);
            department.setIsActive(newActive);
            Department updated = departmentRepository.save(department);

            audit.record(actorId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_DEPARTMENT, code,
                    AuditJson.object()
                            .put("oldName", oldName)
                            .put("newName", updated.getDepartmentName())
                            .put("oldType", oldType)
                            .put("newType", updated.getDepartmentType())
                            .put("oldHasBeds", String.valueOf(oldHasBeds))
                            .put("newHasBeds", String.valueOf(updated.getHasBeds()))
                            .put("oldIsActive", String.valueOf(oldActive))
                            .put("newIsActive", String.valueOf(updated.getIsActive()))
                            .build());
            return updated;
        });

        return toResponse(saved);
    }

    @Override
    public void deleteDepartment(String departmentCode, String actorId) {
        Department department = requireDepartment(departmentCode);
        String code = department.getDepartmentCode();

        // Mandatory validation against every table referencing department(department_code)
        long staffCount = departmentRepository.countLinkedStaff(code);
        long bedCount = departmentRepository.countBeds(code);
        long inpatientCount = departmentRepository.countInpatientRecords(code);
        long encounterCount = departmentRepository.countEncounters(code);
        long queueCounterCount = departmentRepository.countQueueCounters(code);
        long alertCount = departmentRepository.countMedicalAlerts(code);

        List<String> blockers = new ArrayList<>();
        if (staffCount > 0) {
            blockers.add(staffCount + " nhân viên");
        }
        if (bedCount > 0) {
            blockers.add(bedCount + " giường bệnh");
        }
        if (inpatientCount > 0) {
            blockers.add(inpatientCount + " bệnh án nội trú");
        }
        if (encounterCount > 0 || queueCounterCount > 0) {
            blockers.add((encounterCount + queueCounterCount) + " lượt khám/hàng chờ");
        }
        if (alertCount > 0) {
            blockers.add(alertCount + " cảnh báo y tế");
        }

        if (!blockers.isEmpty()) {
            String refusalMessage = "Không thể xóa khoa/phòng vì vẫn còn dữ liệu liên quan: "
                    + String.join(", ", blockers)
                    + ". Vui lòng chuyển sang trạng thái ngừng hoạt động.";
            audit.recordRefusal(actorId, AuditConstants.ACTION_DELETE, AuditConstants.ENTITY_DEPARTMENT, code,
                    AuditJson.object()
                            .put("reason", DepartmentErrorCode.DEPARTMENT_DELETE_HAS_DEPENDENCIES.code())
                            .put("reasonMessage", refusalMessage)
                            .put("dependencies", String.join(", ", blockers))
                            .build());
            throw new AppException(DepartmentErrorCode.DEPARTMENT_DELETE_HAS_DEPENDENCIES, refusalMessage);
        }

        writeTransaction.executeWithoutResult(status -> {
            departmentRepository.delete(department);
            audit.record(actorId, AuditConstants.ACTION_DELETE, AuditConstants.ENTITY_DEPARTMENT, code,
                    AuditJson.object()
                            .put("departmentName", department.getDepartmentName())
                            .put("departmentType", department.getDepartmentType())
                            .build());
        });
    }

    private Department requireDepartment(String departmentCode) {
        if (departmentCode == null || departmentCode.isBlank()) {
            throw new AppException(DepartmentErrorCode.DEPARTMENT_NOT_FOUND);
        }
        String normalized = departmentCode.strip();
        return departmentRepository.findById(normalized)
                .orElseThrow(() -> new AppException(DepartmentErrorCode.DEPARTMENT_NOT_FOUND));
    }

    private DepartmentResponse toResponse(Department department) {
        String code = department.getDepartmentCode();
        return new DepartmentResponse(
                code,
                department.getDepartmentName(),
                department.getDepartmentType(),
                Boolean.TRUE.equals(department.getHasBeds()),
                Boolean.TRUE.equals(department.getIsActive()),
                departmentRepository.countLinkedStaff(code),
                departmentRepository.countBeds(code)
        );
    }
}
