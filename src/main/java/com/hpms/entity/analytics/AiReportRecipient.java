package com.hpms.entity.analytics;

import com.hpms.enums.AiReportChannel;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Configured delivery destination (Email address or Telegram chat/group ID) for AI executive reports.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(
        name = "ai_report_recipient",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_ai_report_recipient_channel_dest",
                columnNames = {"channel", "destination"}
        )
)
public class AiReportRecipient {

    @Id
    @Column(name = "recipient_id", length = 50)
    private String recipientId;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 20)
    private AiReportChannel channel;

    @Column(name = "destination", nullable = false, length = 255)
    private String destination;

    @Column(name = "label", length = 120)
    private String label;

    @Builder.Default
    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "created_by", length = 50)
    private String createdBy;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Builder.Default
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
