package com.hpms.service.paraclinical.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.ParaclinicalConstants;
import com.hpms.dto.request.paraclinical.CreateParaclinicalOrderRequest;
import com.hpms.dto.response.paraclinical.ParaclinicalOrderResponse;
import com.hpms.dto.response.paraclinical.ParaclinicalServiceResponse;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.paraclinical.ParaclinicalOrder;
import com.hpms.entity.paraclinical.ParaclinicalOrderDetail;
import com.hpms.entity.paraclinical.ParaclinicalService;
import com.hpms.enums.EncounterStatus;
import com.hpms.enums.ParaclinicalStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.BaseErrorCode;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.ParaclinicalErrorCode;
import com.hpms.mapper.ParaclinicalMapper;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderDetailRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderRepository;
import com.hpms.repository.paraclinical.ParaclinicalServiceRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.paraclinical.Idempotent;
import com.hpms.service.paraclinical.ParaclinicalOrderAssembler;
import com.hpms.service.paraclinical.ParaclinicalOrderService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ParaclinicalOrderServiceImpl implements ParaclinicalOrderService {

    private static final String REFUSAL_NOT_EXAMINING_DOCTOR = "NOT_EXAMINING_DOCTOR";
    private static final String REFUSAL_NOT_IN_PROGRESS = "NOT_IN_PROGRESS";
    private static final String REFUSAL_ALREADY_ORDERED = "ALREADY_ORDERED";

    private final ClinicalEncounterRepository encounterRepository;
    private final ParaclinicalOrderRepository orderRepository;
    private final ParaclinicalOrderDetailRepository detailRepository;
    private final ParaclinicalServiceRepository serviceRepository;
    private final MedicalStaffRepository medicalStaffRepository;
    private final EncounterAccessPolicy accessPolicy;
    private final ParaclinicalOrderAssembler assembler;
    private final CodeGenerator codeGenerator;
    private final AccountAuditRecorder audit;
    private final Clock clock;

    public ParaclinicalOrderServiceImpl(ClinicalEncounterRepository encounterRepository,
                                        ParaclinicalOrderRepository orderRepository,
                                        ParaclinicalOrderDetailRepository detailRepository,
                                        ParaclinicalServiceRepository serviceRepository,
                                        MedicalStaffRepository medicalStaffRepository,
                                        EncounterAccessPolicy accessPolicy,
                                        ParaclinicalOrderAssembler assembler,
                                        CodeGenerator codeGenerator,
                                        AccountAuditRecorder audit,
                                        Clock clock) {
        this.encounterRepository = encounterRepository;
        this.orderRepository = orderRepository;
        this.detailRepository = detailRepository;
        this.serviceRepository = serviceRepository;
        this.medicalStaffRepository = medicalStaffRepository;
        this.accessPolicy = accessPolicy;
        this.assembler = assembler;
        this.codeGenerator = codeGenerator;
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ParaclinicalServiceResponse> listServices() {
        return serviceRepository.findByIsActiveTrueOrderByServiceTypeAscServiceNameAsc().stream()
                .map(ParaclinicalMapper::toService)
                .toList();
    }

    @Override
    @Transactional
    public Idempotent<ParaclinicalOrderResponse> create(String encounterId, CreateParaclinicalOrderRequest request,
                                                        String actorUserId) {
        List<String> serviceCodes = distinctCodes(request.serviceCodes());

        // Codes first, before anything is loaded: taking a code clears the persistence context (see
        // CodeSequenceRepository.increment), which would detach an encounter loaded earlier and silently drop its
        // status change. A refused order rolls its numbers back with the transaction.
        String orderId = codeGenerator.next(ParaclinicalConstants.ORDER_CODE_PREFIX);
        List<String> detailIds = new ArrayList<>();
        for (int i = 0; i < serviceCodes.size(); i++) {
            detailIds.add(codeGenerator.next(ParaclinicalConstants.DETAIL_CODE_PREFIX));
        }

        // the row lock serialises two submissions of the same encounter: the second one finds the first one's order
        ClinicalEncounter encounter = encounterRepository.findByIdForUpdate(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        String staffId = accessPolicy.staffIdOf(actorUserId).orElse(null);

        if (!accessPolicy.mayHandleParaclinical(staffId, encounter)) {
            refuse(actorUserId, encounterId, REFUSAL_NOT_EXAMINING_DOCTOR, ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        }
        ParaclinicalOrder existing = orderRepository.findByEncounterId(encounterId).orElse(null);
        if (existing != null) {
            if (!isSameOrder(existing, request.provisionalDiagnosis(), serviceCodes)) {
                refuse(actorUserId, encounterId, REFUSAL_ALREADY_ORDERED, ParaclinicalErrorCode.ORDER_ALREADY_EXISTS);
            }
            // The same request again (a double click, a retry after a lost response): answer with the order that
            // exists. The numbers taken above must not be spent on a request that creates nothing, so this
            // transaction ends in a rollback; it has changed nothing else.
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return Idempotent.replay(assembler.assemble(existing));
        }
        if (!EncounterStatus.IN_PROGRESS.is(encounter.getStatus()) || Boolean.TRUE.equals(encounter.getIsLocked())) {
            refuse(actorUserId, encounterId, REFUSAL_NOT_IN_PROGRESS, ParaclinicalErrorCode.ENCOUNTER_NOT_IN_PROGRESS);
        }

        List<ParaclinicalService> services = findServices(serviceCodes);
        Instant now = clock.instant();

        ParaclinicalOrder order = orderRepository.save(ParaclinicalOrder.builder()
                .orderId(orderId)
                .encounter(encounter)
                .orderDateTime(now)
                .provisionalDiagnosis(request.provisionalDiagnosis().strip())
                .overallStatus(ParaclinicalStatus.PENDING.name())
                .orderedBy(medicalStaffRepository.getReferenceById(staffId))
                .createdAt(now)
                .updatedAt(now)
                .build());

        List<ParaclinicalOrderDetail> details = new ArrayList<>();
        for (int i = 0; i < services.size(); i++) {
            ParaclinicalService service = services.get(i);
            details.add(ParaclinicalOrderDetail.builder()
                    .detailId(detailIds.get(i))
                    .order(order)
                    .service(service)
                    .serviceType(service.getServiceType())
                    .detailStatus(ParaclinicalStatus.PENDING.name())
                    .createdAt(now)
                    .updatedAt(now)
                    .build());
        }
        detailRepository.saveAll(details);

        encounter.setStatus(EncounterStatus.AWAITING_LAB.name());

        // only codes and states are recorded, never the diagnosis text: the audit trail is not a second medical record
        audit.record(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_PARACLINICAL_ORDER,
                order.getOrderId(),
                AuditJson.object()
                        .put("encounterId", encounterId)
                        .put("services", services.stream().map(ParaclinicalService::getServiceCode).toList())
                        .change("encounterStatus", EncounterStatus.IN_PROGRESS.name(), EncounterStatus.AWAITING_LAB.name())
                        .build());
        return Idempotent.fresh(assembler.assemble(order));
    }

    @Override
    @Transactional(readOnly = true)
    public ParaclinicalOrderResponse get(String encounterId, String actorUserId) {
        ClinicalEncounter encounter = encounterRepository.findById(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        String staffId = accessPolicy.staffIdOf(actorUserId).orElse(null);
        if (!accessPolicy.mayHandleParaclinical(staffId, encounter)) {
            throw new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        }
        ParaclinicalOrder order = orderRepository.findByEncounterId(encounterId)
                .orElseThrow(() -> new AppException(ParaclinicalErrorCode.ORDER_NOT_FOUND));
        return assembler.assemble(order);
    }

    /** Whether the request asks for what the order already is: the same diagnosis and the same set of services. */
    private boolean isSameOrder(ParaclinicalOrder order, String diagnosis, List<String> serviceCodes) {
        if (!order.getProvisionalDiagnosis().equals(diagnosis.strip())) {
            return false;
        }
        Set<String> ordered = detailRepository.findByOrderId(order.getOrderId()).stream()
                .map(line -> line.getService().getServiceCode())
                .collect(Collectors.toSet());
        return ordered.equals(new HashSet<>(serviceCodes));
    }

    /** The requested codes without surrounding spaces or repeats, in the order requested. */
    private static List<String> distinctCodes(List<String> requestedCodes) {
        return new ArrayList<>(new LinkedHashSet<>(requestedCodes.stream().map(String::strip).toList()));
    }

    /** The catalog entries of the codes, in the same order; any code unknown or retired fails the order. */
    private List<ParaclinicalService> findServices(List<String> codes) {
        Map<String, ParaclinicalService> found = serviceRepository.findByServiceCodeInAndIsActiveTrue(codes).stream()
                .collect(Collectors.toMap(ParaclinicalService::getServiceCode, Function.identity()));
        if (found.size() != codes.size()) {
            throw new AppException(ParaclinicalErrorCode.SERVICE_NOT_AVAILABLE);
        }
        return codes.stream().map(found::get).toList();
    }

    /** Keeps a trace of the refused attempt (its own transaction survives the rollback), then fails the request. */
    private void refuse(String actorUserId, String encounterId, String reason,
                        BaseErrorCode error) {
        audit.recordRefusal(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_PARACLINICAL_ORDER,
                encounterId, AuditJson.object().put("reason", reason).build());
        throw new AppException(error);
    }
}
