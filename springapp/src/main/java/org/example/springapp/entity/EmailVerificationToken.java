package org.example.springapp.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.ToString;

import java.time.Instant;

@Entity
@Table(
    name = "email_verification_tokens",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_email_verification_request_id", columnNames = "request_id"),
        @UniqueConstraint(name = "uk_email_verification_token_hash", columnNames = "token_hash")
    },
    indexes = {
        @Index(name = "idx_email_verification_email_used", columnList = "email, used"),
        @Index(name = "idx_email_verification_expires_at", columnList = "expires_at")
    }
)
@Data
public class EmailVerificationToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 254)
    private String email;

    @Column(name = "request_id", nullable = false, length = 64)
    private String requestId;

    @ToString.Exclude
    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;

    @Column(name = "created_at", nullable = false, columnDefinition = "DATETIME(6)")
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false, columnDefinition = "DATETIME(6)")
    private Instant expiresAt;

    @Column(nullable = false, columnDefinition = "TINYINT(1)")
    private boolean verified = false;

    @Column(name = "verified_at", columnDefinition = "DATETIME(6)")
    private Instant verifiedAt;

    @Column(nullable = false, columnDefinition = "TINYINT(1)")
    private boolean used = false;

    @Column(name = "used_at", columnDefinition = "DATETIME(6)")
    private Instant usedAt;
}
