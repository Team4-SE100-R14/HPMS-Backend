package com.hpms.service.paraclinical.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.request.paraclinical.CreateParaclinicalServiceRequest;
import com.hpms.dto.request.paraclinical.UpdateParaclinicalServiceRequest;
import com.hpms.dto.response.paraclinical.AdminParaclinicalServiceResponse;
import com.hpms.entity.paraclinical.ParaclinicalService;
import com.hpms.enums.ParaclinicalServiceType;
import com.hpms.exception.AppException;
import com.hpms.exception.ParaclinicalErrorCode;
import com.hpms.exception.SystemErrorCode;
import com.hpms.mapper.ParaclinicalMapper;
import com.hpms.repository.paraclinical.ParaclinicalServiceRepository;
import com.hpms.service.paraclinical.ParaclinicalServiceAdminService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import com.hpms.util.TextUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Administrative CRUD and activation management for the paraclinical (CLS) service catalog.
 * Deactivating a service removes it from new Doctor CLS orders while preserving readability on historical orders.
 */
@Slf4j
@Service
public class ParaclinicalServiceAdminServiceImpl implements ParaclinicalServiceAdminService {

    private final ParaclinicalServiceRepository serviceRepository;
    private final AccountAuditRecorder audit;

    public ParaclinicalServiceAdminServiceImpl(ParaclinicalServiceRepository serviceRepository,
                                               AccountAuditRecorder audit) {
        this.serviceRepository = serviceRepository;
        this.audit = audit;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AdminParaclinicalServiceResponse> listServices(Filter filter) {
        Filter effective = filter == null ? new Filter(false, null, null) : filter;
        String normalizedType = effective.serviceType() == null
                ? null
                : parseServiceType(effective.serviceType()).name();
        String query = effective.query() == null ? null : effective.query().trim().toLowerCase(Locale.ROOT);

        List<ParaclinicalService> rows = effective.activeOnly()
                ? serviceRepository.findByIsActiveTrueOrderByServiceTypeAscServiceNameAsc()
                : serviceRepository.findAllByOrderByServiceTypeAscServiceNameAsc();

        return rows.stream()
                .filter(service -> normalizedType == null || normalizedType.equals(service.getServiceType()))
                .filter(service -> matchesQuery(service, query))
                .map(ParaclinicalMapper::toAdminService)
                .toList();
    }

    @Override
    @Transactional
    public AdminParaclinicalServiceResponse createService(CreateParaclinicalServiceRequest request, String actorUserId) {
        String code = request.serviceCode().trim().toUpperCase(Locale.ROOT);
        String name = request.serviceName().trim();
        ParaclinicalServiceType type = parseServiceType(request.serviceType());
        String description = TextUtil.blankToNull(request.description());
        boolean requiresMedia = Boolean.TRUE.equals(request.requiresMediaAttachment());

        if (serviceRepository.existsByServiceCodeIgnoreCase(code)) {
            audit.recordRefusal(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_PARACLINICAL_SERVICE, code,
                    AuditJson.object().put("reason", ParaclinicalErrorCode.SERVICE_CODE_ALREADY_EXISTS.code()).build());
            throw new AppException(ParaclinicalErrorCode.SERVICE_CODE_ALREADY_EXISTS);
        }

        ParaclinicalService saved = serviceRepository.save(ParaclinicalService.builder()
                .serviceCode(code)
                .serviceName(name)
                .serviceType(type.name())
                .description(description)
                .requiresMediaAttachment(requiresMedia)
                .isActive(true)
                .build());

        audit.record(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_PARACLINICAL_SERVICE, code,
                AuditJson.object()
                        .put("serviceCode", code)
                        .put("serviceName", name)
                        .put("serviceType", type.name())
                        .put("requiresMediaAttachment", String.valueOf(requiresMedia))
                        .put("isActive", "true")
                        .build());

        log.info("Paraclinical service created by user ID {}: {} ({})", actorUserId, code, type.name());
        return ParaclinicalMapper.toAdminService(saved);
    }

    @Override
    @Transactional
    public AdminParaclinicalServiceResponse updateService(String serviceCode, UpdateParaclinicalServiceRequest request,
                                                          String actorUserId) {
        String lookupCode = serviceCode == null ? "" : serviceCode.trim();
        ParaclinicalService existing = serviceRepository.findById(lookupCode)
                .orElseThrow(() -> new AppException(ParaclinicalErrorCode.SERVICE_NOT_FOUND));

        AuditJson diff = AuditJson.object();
        boolean changed = false;

        if (request.serviceName() != null) {
            String nextName = request.serviceName().trim();
            if (nextName.length() < 2) {
                throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                        "Tên dịch vụ phải từ 2 đến 255 ký tự");
            }
            if (!Objects.equals(existing.getServiceName(), nextName)) {
                diff.change("serviceName", existing.getServiceName(), nextName);
                existing.setServiceName(nextName);
                changed = true;
            }
        }

        if (request.serviceType() != null) {
            String nextType = parseServiceType(request.serviceType()).name();
            if (!Objects.equals(existing.getServiceType(), nextType)) {
                diff.change("serviceType", existing.getServiceType(), nextType);
                existing.setServiceType(nextType);
                changed = true;
            }
        }

        if (request.description() != null) {
            String nextDesc = TextUtil.blankToNull(request.description());
            if (!Objects.equals(existing.getDescription(), nextDesc)) {
                diff.change("description",
                        existing.getDescription() == null ? "" : existing.getDescription(),
                        nextDesc == null ? "" : nextDesc);
                existing.setDescription(nextDesc);
                changed = true;
            }
        }

        if (request.requiresMediaAttachment() != null) {
            boolean prev = Boolean.TRUE.equals(existing.getRequiresMediaAttachment());
            boolean next = request.requiresMediaAttachment();
            if (prev != next) {
                diff.change("requiresMediaAttachment", String.valueOf(prev), String.valueOf(next));
                existing.setRequiresMediaAttachment(next);
                changed = true;
            }
        }

        if (request.isActive() != null) {
            boolean prev = Boolean.TRUE.equals(existing.getIsActive());
            boolean next = request.isActive();
            if (prev != next) {
                diff.change("isActive", String.valueOf(prev), String.valueOf(next));
                existing.setIsActive(next);
                changed = true;
            }
        }

        if (changed) {
            existing = serviceRepository.save(existing);
            audit.record(actorUserId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_PARACLINICAL_SERVICE,
                    existing.getServiceCode(), diff.build());
            log.info("Paraclinical service updated by user ID {}: {}", actorUserId, existing.getServiceCode());
        }

        return ParaclinicalMapper.toAdminService(existing);
    }

    private static ParaclinicalServiceType parseServiceType(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Loại dịch vụ chỉ chấp nhận LABORATORY (Xét nghiệm) hoặc IMAGING (Chẩn đoán hình ảnh)");
        }
        try {
            return ParaclinicalServiceType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Loại dịch vụ chỉ chấp nhận LABORATORY (Xét nghiệm) hoặc IMAGING (Chẩn đoán hình ảnh)");
        }
    }

    private static boolean matchesQuery(ParaclinicalService service, String query) {
        if (query == null || query.isEmpty()) {
            return true;
        }
        return contains(service.getServiceCode(), query)
                || contains(service.getServiceName(), query)
                || contains(service.getDescription(), query);
    }

    private static boolean contains(String haystack, String needle) {
        return haystack != null && haystack.toLowerCase(Locale.ROOT).contains(needle);
    }
}
