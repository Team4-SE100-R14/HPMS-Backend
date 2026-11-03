package com.hpms.entity.analytics;

import lombok.*;
import com.hpms.entity.auth.UserAccount;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;

/**
 * Append-only system security and HIPAA/PHI audit trail.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "system_audit_log")
public class SystemAuditLog {

    @Id
    @Column(name = "log_id", length = 50)
    private String logId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_id")
    private UserAccount actor;

    @Builder.Default
    @Column(name = "action_timestamp", nullable = false)
    private Instant actionTimestamp = Instant.now();

    @Column(name = "action_type", nullable = false, length = 50)
    private String actionType;

    @Column(name = "data_entity", nullable = false, length = 100)
    private String dataEntity;

    @Column(name = "target_id", length = 50)
    private String targetId;

    @Column(name = "outcome", nullable = false, length = 20)
    private String outcome;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "change_diff", columnDefinition = "jsonb")
    private String changeDiff;

    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
