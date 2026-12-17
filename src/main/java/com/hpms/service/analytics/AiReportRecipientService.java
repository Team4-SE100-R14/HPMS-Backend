package com.hpms.service.analytics;

import com.hpms.dto.request.analytics.AiReportRecipientRequest;
import com.hpms.dto.response.analytics.AiReportRecipientResponse;

import java.util.List;

/** Manages Email and Telegram delivery destinations for AI executive reports. */
public interface AiReportRecipientService {

    List<AiReportRecipientResponse> listAll();

    AiReportRecipientResponse create(String actorUserId, AiReportRecipientRequest request);

    AiReportRecipientResponse update(String actorUserId, String recipientId, AiReportRecipientRequest request);

    void delete(String actorUserId, String recipientId);

    List<String> activeEmails();

    List<String> activeTelegramChatIds();
}
