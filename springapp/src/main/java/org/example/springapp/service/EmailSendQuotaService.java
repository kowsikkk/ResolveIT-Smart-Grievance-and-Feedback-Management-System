package org.example.springapp.service;

import org.example.springapp.entity.EmailSendQuota;
import org.example.springapp.repository.EmailSendQuotaRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * Enforces a persistent global daily email sending cap stored in email_send_quotas.
 * Survives container restarts and works across multiple backend instances.
 */
@Service
public class EmailSendQuotaService {

    private final EmailSendQuotaRepository quotaRepository;
    private final int dailyLimit;
    private final Clock clock;

    @Autowired
    public EmailSendQuotaService(
            EmailSendQuotaRepository quotaRepository,
            @Value("${app.email.global-daily-limit:100}") int dailyLimit
    ) {
        this(quotaRepository, dailyLimit, Clock.systemUTC());
    }

    EmailSendQuotaService(
            EmailSendQuotaRepository quotaRepository,
            int dailyLimit,
            Clock clock
    ) {
        this.quotaRepository = quotaRepository;
        this.dailyLimit = Math.max(1, dailyLimit);
        this.clock = clock;
    }

    @Transactional
    public void reserveDailySlot() {
        Instant now = Instant.now(clock);
        LocalDate todayUtc = LocalDate.ofInstant(now, ZoneOffset.UTC);

        if (!quotaRepository.existsById(todayUtc)) {
            EmailSendQuota row = new EmailSendQuota();
            row.setQuotaDate(todayUtc);
            row.setSentCount(0);
            row.setUpdatedAt(now);
            try {
                quotaRepository.saveAndFlush(row);
            } catch (DataIntegrityViolationException ignored) {
                // Another concurrent request created today's quota row first.
            }
        }

        int updated = quotaRepository.tryIncrementIfBelowLimit(todayUtc, dailyLimit, now);
        if (updated == 0) {
            Instant nextResetUtc = todayUtc.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
            long retryAfter = Math.max(1, Duration.between(now, nextResetUtc).toSeconds());
            throw new GlobalRateLimitException(
                    "Daily email sending limit reached. Please try again later.",
                    retryAfter
            );
        }
    }
}
