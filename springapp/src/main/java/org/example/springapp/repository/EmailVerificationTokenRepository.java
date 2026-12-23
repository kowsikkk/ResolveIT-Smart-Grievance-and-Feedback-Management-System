package org.example.springapp.repository;

import org.example.springapp.entity.EmailVerificationToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface EmailVerificationTokenRepository extends JpaRepository<EmailVerificationToken, Long> {

    Optional<EmailVerificationToken> findByEmailAndTokenHash(String email, String tokenHash);

    Optional<EmailVerificationToken> findByEmailAndRequestId(String email, String requestId);

    List<EmailVerificationToken> findByEmailAndUsedFalse(String email);

    void deleteByExpiresAtBefore(Instant cutoff);
}
