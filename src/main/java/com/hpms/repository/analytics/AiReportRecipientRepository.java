package com.hpms.repository.analytics;

import com.hpms.entity.analytics.AiReportRecipient;
import com.hpms.enums.AiReportChannel;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AiReportRecipientRepository extends JpaRepository<AiReportRecipient, String> {

    List<AiReportRecipient> findAllByOrderByChannelAscCreatedAtAsc();

    List<AiReportRecipient> findAllByActiveTrueOrderByChannelAscCreatedAtAsc();

    boolean existsByChannelAndDestinationIgnoreCase(AiReportChannel channel, String destination);

    boolean existsByChannelAndDestinationIgnoreCaseAndRecipientIdNot(
            AiReportChannel channel, String destination, String recipientId);
}
