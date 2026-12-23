package org.example.springapp.service;

public interface TransactionalEmailClient {
    void sendTextEmail(String toEmail, String subject, String textContent);

    default void sendVerificationEmail(
            String toEmail,
            String verificationToken,
            long expiryMinutes,
            String subject,
            String textContent
    ) {
        sendTextEmail(toEmail, subject, textContent);
    }
}
