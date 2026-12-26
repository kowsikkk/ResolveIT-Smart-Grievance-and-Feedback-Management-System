package org.example.springapp.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.Instant;

@Entity
@Table(
        name = "admin_audit_logs",
        indexes = {
                @Index(name = "idx_admin_audit_created_at", columnList = "created_at"),
                @Index(name = "idx_admin_audit_target_user_id", columnList = "target_user_id")
        }
)
@Data
public class AdminAuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "actor_username", nullable = false)
    private String actorUsername;

    @Column(nullable = false, length = 64)
    private String action;

    @Column(name = "target_user_id")
    private Long targetUserId;

    @Column(name = "target_username", nullable = false)
    private String targetUsername;

    @Column(name = "target_role", nullable = false, length = 32)
    private String targetRole;

    @Column(length = 500)
    private String details;

    @Column(name = "created_at", nullable = false, columnDefinition = "DATETIME(6)")
    private Instant createdAt;
}
