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

    private final AiReportRecipientRepository recipientRepository;
    private final Clock clock;

    public AiReportRecipientServiceImpl(AiReportRecipientRepository recipientRepository, Clock clock) {
        this.recipientRepository = recipientRepository;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AiReportRecipientResponse> listAll() {
        return recipientRepository.findAllByOrderByChannelAscCreatedAtAsc().stream()
                .map(AiReportRecipientServiceImpl::mapToResponse)
                .toList();
    }

    @Override
    @Transactional
    public AiReportRecipientResponse create(String actorUserId, AiReportRecipientRequest request) {
        String normalizedDestination = normalizeAndValidateDestination(request.channel(), request.destination());
        if (recipientRepository.existsByChannelAndDestinationIgnoreCase(request.channel(), normalizedDestination)) {
            throw new AppException(ReportErrorCode.AI_RECIPIENT_DUPLICATE);
        }
        Instant now = clock.instant();
        AiReportRecipient recipient = AiReportRecipient.builder()
                .recipientId("rcp_" + UUID.randomUUID())
                .channel(request.channel())
                .destination(normalizedDestination)
                .label(trimToNull(request.label()))
                .active(request.active() == null || request.active())
                .createdBy(actorUserId)
                .createdAt(now)
                .updatedAt(now)
                .build();
        return mapToResponse(recipientRepository.save(recipient));
    }

    @Override
    @Transactional
    public AiReportRecipientResponse update(String actorUserId, String recipientId, AiReportRecipientRequest request) {
        AiReportRecipient existingRecipient = recipientRepository.findById(recipientId)
                .orElseThrow(() -> new AppException(ReportErrorCode.AI_RECIPIENT_NOT_FOUND));
        String normalizedDestination = normalizeAndValidateDestination(request.channel(), request.destination());
        if (recipientRepository.existsByChannelAndDestinationIgnoreCaseAndRecipientIdNot(
                request.channel(), normalizedDestination, recipientId)) {
            throw new AppException(ReportErrorCode.AI_RECIPIENT_DUPLICATE);
        }
        existingRecipient.setChannel(request.channel());
        existingRecipient.setDestination(normalizedDestination);
        existingRecipient.setLabel(trimToNull(request.label()));
        if (request.active() != null) {
            existingRecipient.setActive(request.active());
        }
        existingRecipient.setUpdatedAt(clock.instant());
        return mapToResponse(recipientRepository.save(existingRecipient));
    }

    @Override
    @Transactional
    public void delete(String actorUserId, String recipientId) {
        if (!recipientRepository.existsById(recipientId)) {
            throw new AppException(ReportErrorCode.AI_RECIPIENT_NOT_FOUND);
        }
        recipientRepository.deleteById(recipientId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> activeEmails() {
        return recipientRepository.findAllByActiveTrueOrderByChannelAscCreatedAtAsc().stream()
                .filter(recipient -> recipient.getChannel() == AiReportChannel.EMAIL)
                .map(AiReportRecipient::getDestination)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> activeTelegramChatIds() {
        return recipientRepository.findAllByActiveTrueOrderByChannelAscCreatedAtAsc().stream()
                .filter(recipient -> recipient.getChannel() == AiReportChannel.TELEGRAM)
                .map(AiReportRecipient::getDestination)
                .toList();
    }

    private static String normalizeAndValidateDestination(AiReportChannel channel, String rawDestination) {
        if (channel == null || rawDestination == null || rawDestination.isBlank()) {
            throw new AppException(ReportErrorCode.AI_RECIPIENT_INVALID);
        }
        String trimmedDestination = rawDestination.trim();
        if (channel == AiReportChannel.EMAIL) {
            String lowercaseEmail = trimmedDestination.toLowerCase(Locale.ROOT);
            if (!EMAIL_PATTERN.matcher(lowercaseEmail).matches()) {
                throw new AppException(ReportErrorCode.AI_RECIPIENT_INVALID);
            }
            return lowercaseEmail;
        }
        if (!TELEGRAM_CHAT_ID_PATTERN.matcher(trimmedDestination).matches()) {
            throw new AppException(ReportErrorCode.AI_RECIPIENT_INVALID);
        }
        return trimmedDestination;
    }

    private static String trimToNull(String rawValue) {
        if (rawValue == null) {
            return null;
        }
        String trimmedValue = rawValue.trim();
        return trimmedValue.isEmpty() ? null : trimmedValue;
    }

    private static AiReportRecipientResponse mapToResponse(AiReportRecipient recipient) {
        return new AiReportRecipientResponse(
                recipient.getRecipientId(),
                recipient.getChannel(),
                recipient.getDestination(),
                recipient.getLabel(),
                recipient.isActive(),
                recipient.getCreatedAt(),
                recipient.getUpdatedAt()
        );
    }
}
