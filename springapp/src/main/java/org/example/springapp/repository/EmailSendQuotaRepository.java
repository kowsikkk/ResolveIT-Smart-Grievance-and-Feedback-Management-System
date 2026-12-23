package org.example.springapp.repository;

import org.example.springapp.entity.EmailSendQuota;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDate;

@Repository
public interface EmailSendQuotaRepository extends JpaRepository<EmailSendQuota, LocalDate> {

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE EmailSendQuota q SET q.sentCount = q.sentCount + 1, q.updatedAt = :now WHERE q.quotaDate = :quotaDate AND q.sentCount < :dailyLimit")
    int tryIncrementIfBelowLimit(
            @Param("quotaDate") LocalDate quotaDate,
            @Param("dailyLimit") int dailyLimit,
            @Param("now") Instant now
    );
}
