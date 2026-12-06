package com.hpms.service.analytics.impl;

import com.hpms.dto.request.analytics.AiReportRecipientRequest;
import com.hpms.dto.response.analytics.AiReportRecipientResponse;
import com.hpms.entity.analytics.AiReportRecipient;
import com.hpms.enums.AiReportChannel;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.repository.analytics.AiReportRecipientRepository;
import com.hpms.service.analytics.AiReportRecipientService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class AiReportRecipientServiceImpl implements AiReportRecipientService {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$");
    private static final Pattern TELEGRAM_CHAT_ID_PATTERN = Pattern.compile("^-?\\d{4,20}$");

    private final AiReportRecipientRepository repository;
    private final Clock clock;

    public AiReportRecipientServiceImpl(AiReportRecipientRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AiReportRecipientResponse> listAll() {
        return repository.findAllByOrderByChannelAscCreatedAtAsc().stream()
                .map(AiReportRecipientServiceImpl::toResponse)
                .toList();
    }

    @Override
    @Transactional
    public AiReportRecipientResponse create(String actorUserId, AiReportRecipientRequest request) {
        String normalized = normalizeAndValidate(request.channel(), request.destination());
        if (repository.existsByChannelAndDestinationIgnoreCase(request.channel(), normalized)) {
            throw new AppException(ReportErrorCode.AI_RECIPIENT_DUPLICATE);
        }
        Instant now = clock.instant();
        AiReportRecipient entity = AiReportRecipient.builder()
                .recipientId("rcp_" + UUID.randomUUID())
                .channel(request.channel())
                .destination(normalized)
                .label(trimToNull(request.label()))
                .active(request.active() == null || request.active())
                .createdBy(actorUserId)
                .createdAt(now)
                .updatedAt(now)
                .build();
        return toResponse(repository.save(entity));
    }

    @Override
    @Transactional
    public AiReportRecipientResponse update(String actorUserId, String recipientId, AiReportRecipientRequest request) {
        AiReportRecipient existing = repository.findById(recipientId)
                .orElseThrow(() -> new AppException(ReportErrorCode.AI_RECIPIENT_NOT_FOUND));
        String normalized = normalizeAndValidate(request.channel(), request.destination());
        if (repository.existsByChannelAndDestinationIgnoreCaseAndRecipientIdNot(
                request.channel(), normalized, recipientId)) {
            throw new AppException(ReportErrorCode.AI_RECIPIENT_DUPLICATE);
        }
        existing.setChannel(request.channel());
        existing.setDestination(normalized);
        existing.setLabel(trimToNull(request.label()));
        if (request.active() != null) {
            existing.setActive(request.active());
        }
        existing.setUpdatedAt(clock.instant());
        return toResponse(repository.save(existing));
    }

    @Override
    @Transactional
    public void delete(String actorUserId, String recipientId) {
        if (!repository.existsById(recipientId)) {
            throw new AppException(ReportErrorCode.AI_RECIPIENT_NOT_FOUND);
        }
        repository.deleteById(recipientId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> activeEmails() {
        return repository.findAllByActiveTrueOrderByChannelAscCreatedAtAsc().stream()
                .filter(r -> r.getChannel() == AiReportChannel.EMAIL)
                .map(AiReportRecipient::getDestination)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> activeTelegramChatIds() {
        return repository.findAllByActiveTrueOrderByChannelAscCreatedAtAsc().stream()
                .filter(r -> r.getChannel() == AiReportChannel.TELEGRAM)
                .map(AiReportRecipient::getDestination)
                .toList();
    }

    private static String normalizeAndValidate(AiReportChannel channel, String raw) {
        if (channel == null || raw == null || raw.isBlank()) {
            throw new AppException(ReportErrorCode.AI_RECIPIENT_INVALID);
        }
        String trimmed = raw.trim();
        if (channel == AiReportChannel.EMAIL) {
            String lower = trimmed.toLowerCase(Locale.ROOT);
            if (!EMAIL_PATTERN.matcher(lower).matches()) {
                throw new AppException(ReportErrorCode.AI_RECIPIENT_INVALID);
            }
            return lower;
        }
        if (!TELEGRAM_CHAT_ID_PATTERN.matcher(trimmed).matches()) {
            throw new AppException(ReportErrorCode.AI_RECIPIENT_INVALID);
        }
        return trimmed;
    }

    private static String trimToNull(String s) {
        if (s == null) {
            return null;
        }
        String trimmed = s.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static AiReportRecipientResponse toResponse(AiReportRecipient entity) {
        return new AiReportRecipientResponse(
                entity.getRecipientId(),
                entity.getChannel(),
                entity.getDestination(),
                entity.getLabel(),
                entity.isActive(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
