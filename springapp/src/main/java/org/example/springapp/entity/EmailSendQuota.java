package org.example.springapp.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;

import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "email_send_quotas")
@Data
public class EmailSendQuota {

    @Id
    @Column(name = "quota_date", nullable = false)
    private LocalDate quotaDate;

    @Column(name = "sent_count", nullable = false)
    private int sentCount = 0;

    @Column(name = "updated_at", nullable = false, columnDefinition = "DATETIME(6)")
    private Instant updatedAt;
}
