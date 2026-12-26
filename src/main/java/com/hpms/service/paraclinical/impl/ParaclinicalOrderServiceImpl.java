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
import com.hpms.exception.EncounterErrorCode;
import com.hpms.exception.ParaclinicalErrorCode;
import com.hpms.mapper.ParaclinicalMapper;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderDetailRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderRepository;
import com.hpms.repository.paraclinical.ParaclinicalServiceRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.common.Idempotent;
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
    private static final String REFUSAL_OPEN_ORDER = "OPEN_ORDER_EXISTS";
    private static final String REFUSAL_KEY_REUSED = "IDEMPOTENCY_KEY_REUSED";
    private static final String REFUSAL_NOT_COMPLETED = "NOT_COMPLETED";
    private static final String REFUSAL_DOCTOR_ALREADY_EXAMINING = "DOCTOR_ALREADY_EXAMINING";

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

    // ------------------------------------------------------------------
    // Ordering
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public Idempotent<ParaclinicalOrderResponse> create(String encounterId, CreateParaclinicalOrderRequest request,
                                                        String idempotencyKey, String actorUserId) {
        List<String> serviceCodes = distinctCodes(request.serviceCodes());

        // Codes first, before anything is loaded: taking a code clears the persistence context (see
        // CodeSequenceRepository.increment), which would detach an encounter loaded earlier and silently drop its
        // status change. A refused order rolls its numbers back with the transaction.
        String orderId = codeGenerator.next(ParaclinicalConstants.ORDER_CODE_PREFIX);
        List<String> detailIds = new ArrayList<>();
        for (int i = 0; i < serviceCodes.size(); i++) {
            detailIds.add(codeGenerator.next(ParaclinicalConstants.DETAIL_CODE_PREFIX));
        }

        // the row lock serialises two submissions for the same encounter: the second one finds the first one's order
        ClinicalEncounter encounter = encounterRepository.findByIdForUpdate(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        String staffId = accessPolicy.staffIdOf(actorUserId).orElse(null);

        if (!accessPolicy.mayHandleParaclinical(staffId, encounter)) {
            refuse(actorUserId, encounterId, REFUSAL_NOT_EXAMINING_DOCTOR, ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        }

        // The same request again (a double click, a retry after a lost response)? Then answer with the order that
        // request created. The numbers taken above must not be spent on a request that creates nothing, so such a
        // transaction ends in a rollback; it has changed nothing else.
        if (idempotencyKey != null) {
            ParaclinicalOrder byKey = orderRepository.findByEncounterIdAndIdempotencyKey(encounterId, idempotencyKey)
                    .orElse(null);
            if (byKey != null) {
                if (!isSameOrder(byKey, request.provisionalDiagnosis(), serviceCodes)) {
                    refuse(actorUserId, encounterId, REFUSAL_KEY_REUSED, ParaclinicalErrorCode.IDEMPOTENCY_KEY_REUSED);
                }
                return replay(byKey);
            }
        }
        ParaclinicalOrder open = orderRepository.findOpenByEncounterId(encounterId).orElse(null);
        if (open != null) {
            // without a key the only retry that can be recognised is the same request while its order is still open
            if (idempotencyKey == null && isSameOrder(open, request.provisionalDiagnosis(), serviceCodes)) {
                return replay(open);
            }
            refuse(actorUserId, encounterId, REFUSAL_OPEN_ORDER, ParaclinicalErrorCode.OPEN_ORDER_EXISTS);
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
                .idempotencyKey(idempotencyKey)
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

    private Idempotent<ParaclinicalOrderResponse> replay(ParaclinicalOrder order) {
        TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        return Idempotent.replay(assembler.assemble(order));
    }

    // ------------------------------------------------------------------
    // Reading
    // ------------------------------------------------------------------

    @Override
    @Transactional(readOnly = true)
    public List<ParaclinicalOrderResponse> list(String encounterId, String actorUserId) {
        requireExaminingDoctor(encounterId, actorUserId);
        return orderRepository.findAllByEncounterId(encounterId).stream().map(assembler::assemble).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ParaclinicalOrderResponse get(String encounterId, String orderId, String actorUserId) {
        requireExaminingDoctor(encounterId, actorUserId);
        return assembler.assemble(orderOf(encounterId, orderId));
    }

    private ClinicalEncounter requireExaminingDoctor(String encounterId, String actorUserId) {
        ClinicalEncounter encounter = encounterRepository.findById(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        String staffId = accessPolicy.staffIdOf(actorUserId).orElse(null);
        if (!accessPolicy.mayHandleParaclinical(staffId, encounter)) {
            throw new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        }
        return encounter;
    }

    /** The order, which must belong to the encounter named in the path. */
    private ParaclinicalOrder orderOf(String encounterId, String orderId) {
        return orderRepository.findById(orderId)
                .filter(found -> found.getEncounter().getEncounterId().equals(encounterId))
                .orElseThrow(() -> new AppException(ParaclinicalErrorCode.ORDER_NOT_FOUND));
    }

    // ------------------------------------------------------------------
    // The doctor reads the results
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public Idempotent<ParaclinicalOrderResponse> acknowledge(String encounterId, String orderId, String actorUserId) {
        String staffId = accessPolicy.staffIdOf(actorUserId).orElse(null);
        // Lock the doctor row before the encounter so acknowledge and callPatient follow the same lock order and
        // cannot race to leave a doctor with two IN_PROGRESS encounters.
        if (staffId != null) {
            medicalStaffRepository.findByIdForUpdate(staffId);
        }
        ClinicalEncounter encounter = encounterRepository.findByIdForUpdate(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        if (!accessPolicy.mayHandleParaclinical(staffId, encounter)) {
            refuseAcknowledge(actorUserId, orderId, REFUSAL_NOT_EXAMINING_DOCTOR, ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        }
        // the order lock keeps a technician from finishing a line while the doctor confirms the results
        ParaclinicalOrder order = orderRepository.findByIdForUpdate(orderId)
                .filter(found -> found.getEncounter().getEncounterId().equals(encounterId))
                .orElseThrow(() -> new AppException(ParaclinicalErrorCode.ORDER_NOT_FOUND));

        if (order.getAcknowledgedAt() != null) {
            return Idempotent.replay(assembler.assemble(order));
        }
        if (!ParaclinicalStatus.COMPLETED.is(order.getOverallStatus())) {
            refuseAcknowledge(actorUserId, orderId, REFUSAL_NOT_COMPLETED, ParaclinicalErrorCode.ORDER_NOT_COMPLETED);
        }
        if (EncounterStatus.AWAITING_LAB.is(encounter.getStatus()) && encounterRepository.isExamining(staffId)) {
            refuseAcknowledge(actorUserId, orderId, REFUSAL_DOCTOR_ALREADY_EXAMINING,
                    EncounterErrorCode.DOCTOR_ALREADY_EXAMINING);
        }

        Instant now = clock.instant();
        order.setAcknowledgedAt(now);
        order.setAcknowledgedBy(medicalStaffRepository.getReferenceById(staffId));
        order.setUpdatedAt(now);

        AuditJson diff = AuditJson.object()
                .put("encounterId", encounterId)
                .change("acknowledged", "false", "true");
        // ChoKetQuaCLS -> DangKham: the results are in and the doctor has read them
        if (EncounterStatus.AWAITING_LAB.is(encounter.getStatus())) {
            encounter.setStatus(EncounterStatus.IN_PROGRESS.name());
            diff.change("encounterStatus", EncounterStatus.AWAITING_LAB.name(), EncounterStatus.IN_PROGRESS.name());
        }
        audit.record(actorUserId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_PARACLINICAL_ORDER, orderId,
                diff.build());
        return Idempotent.fresh(assembler.assemble(order));
    }

    // ------------------------------------------------------------------
    // Rules
    // ------------------------------------------------------------------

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
    private void refuse(String actorUserId, String encounterId, String reason, BaseErrorCode error) {
        audit.recordRefusal(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_PARACLINICAL_ORDER,
                encounterId, AuditJson.object().put("reason", reason).build());
        throw new AppException(error);
    }

    private void refuseAcknowledge(String actorUserId, String orderId, String reason, BaseErrorCode error) {
        audit.recordRefusal(actorUserId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_PARACLINICAL_ORDER,
                orderId, AuditJson.object().put("reason", reason).build());
        throw new AppException(error);
    }
}
