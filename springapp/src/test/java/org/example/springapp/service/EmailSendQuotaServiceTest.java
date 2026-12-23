package org.example.springapp.service;

import org.example.springapp.entity.EmailSendQuota;
import org.example.springapp.repository.EmailSendQuotaRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailSendQuotaServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-23T12:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 23);

    @Mock
    private EmailSendQuotaRepository quotaRepository;

    @Test
    void initializesDailyRowAndReservesSlotBelowLimit() {
        when(quotaRepository.existsById(TODAY)).thenReturn(false);
        when(quotaRepository.tryIncrementIfBelowLimit(TODAY, 50, NOW)).thenReturn(1);

        EmailSendQuotaService service = new EmailSendQuotaService(quotaRepository, 50, Clock.fixed(NOW, ZoneOffset.UTC));
        assertDoesNotThrow(service::reserveDailySlot);

        verify(quotaRepository).saveAndFlush(any(EmailSendQuota.class));
        verify(quotaRepository).tryIncrementIfBelowLimit(TODAY, 50, NOW);
    }

    @Test
    void handlesConcurrentRowCreationGracefully() {
        when(quotaRepository.existsById(TODAY)).thenReturn(false);
        when(quotaRepository.saveAndFlush(any(EmailSendQuota.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));
        when(quotaRepository.tryIncrementIfBelowLimit(TODAY, 50, NOW)).thenReturn(1);

        EmailSendQuotaService service = new EmailSendQuotaService(quotaRepository, 50, Clock.fixed(NOW, ZoneOffset.UTC));
        assertDoesNotThrow(service::reserveDailySlot);
    }

    @Test
    void throwsGlobalRateLimitExceptionWhenDailyCapReached() {
        when(quotaRepository.existsById(TODAY)).thenReturn(true);
        when(quotaRepository.tryIncrementIfBelowLimit(TODAY, 100, NOW)).thenReturn(0);

        EmailSendQuotaService service = new EmailSendQuotaService(quotaRepository, 100, Clock.fixed(NOW, ZoneOffset.UTC));
        GlobalRateLimitException ex = assertThrows(GlobalRateLimitException.class, service::reserveDailySlot);
        assertEquals(43200L, ex.getRetryAfterSeconds()); // 12 hours until next UTC midnight
    }
}
