package org.example.springapp.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final TransactionalEmailClient emailClient;
    private final String frontendUrl;

    @Autowired
    public EmailService(
            TransactionalEmailClient emailClient,
            @Value("${app.frontend.url:https://resolveit-frontend-swart.vercel.app}") String frontendUrl
    ) {
        this.emailClient = emailClient;
        this.frontendUrl = normalizeBaseUrl(frontendUrl);
    }

    /**
     * Sends a verification email synchronously so the caller can reliably report delivery failures.
     */
    public void sendVerificationEmail(String toEmail, String verificationToken, long expiryMinutes) {
        String encodedToken = URLEncoder.encode(verificationToken, StandardCharsets.UTF_8);
        String encodedEmail = URLEncoder.encode(toEmail, StandardCharsets.UTF_8);
        String verificationLink = frontendUrl + "/verify-email?token=" + encodedToken + "&email=" + encodedEmail;

        String subject = "Email Verification - ResolveIT";
        String body = "Please verify your email by clicking the link below:\n\n" +
                verificationLink + "\n\n" +
                "Click 'Verify Email' to complete your registration.\n" +
                "This verification link will expire in " + expiryMinutes + " minutes.\n\n" +
                "If you did not request this verification, you can safely ignore this email.\n\n" +
                "Thank you,\nResolveIT Team";

        emailClient.sendVerificationEmail(toEmail, verificationToken, expiryMinutes, subject, body);
        log.info("Verification email accepted by email provider.");
    }

    @Async
    public void sendMessageNotification(String toEmail, String senderRole, String messageContent, String complaintSubject, Long complaintId, String messageType) {
        try {
            String safeMessageType = messageType == null ? "Notification" : messageType;
            String safeSenderRole = senderRole == null ? "User" : senderRole;
            String safeSubject = complaintSubject == null ? "" : complaintSubject;
            String safeContent = messageContent == null ? "" : messageContent;

            String subject = "New " + safeMessageType + " Message - Complaint #" + complaintId;
            String body = "You have received a new " + safeMessageType.toLowerCase() + " message from " + safeSenderRole + "\n\n" +
                    "Complaint: " + safeSubject + "\n" +
                    "Complaint ID: #" + complaintId + "\n\n" +
                    "Message: " + safeContent + "\n\n" +
                    "Please login to ResolveIT to view and respond.\n\n" +
                    "Thank you,\nResolveIT Team";

            emailClient.sendTextEmail(toEmail, subject, body);
            log.info("Notification email accepted for complaint #{} from {}", complaintId, safeSenderRole);
        } catch (Exception e) {
            log.error("Failed to send notification email for complaint #{}: {}", complaintId, e.getMessage());
        }
    }

    private String normalizeBaseUrl(String url) {
        if (url == null || url.isBlank()) {
            return "https://resolveit-frontend-swart.vercel.app";
        }
        String trimmed = url.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
