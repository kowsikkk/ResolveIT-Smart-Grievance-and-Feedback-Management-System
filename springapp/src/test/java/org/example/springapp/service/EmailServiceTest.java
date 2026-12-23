package org.example.springapp.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailServiceTest {

    @Mock
    private TransactionalEmailClient emailClient;

    @Test
    void sendVerificationEmailUsesConfiguredFrontendUrlAndEncodesParams() {
        EmailService service = new EmailService(emailClient, "https://resolveit-frontend-swart.vercel.app/");

        service.sendVerificationEmail("user+tag@example.com", "tok_123+abc", 15);

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailClient).sendVerificationEmail(
                eq("user+tag@example.com"),
                eq("tok_123+abc"),
                eq(15L),
                eq("Email Verification - ResolveIT"),
                bodyCaptor.capture()
        );

        String body = bodyCaptor.getValue();
        assertTrue(body.contains("https://resolveit-frontend-swart.vercel.app/verify-email?token=tok_123%2Babc&email=user%2Btag%40example.com"));
        assertTrue(body.contains("expire in 15 minutes"));
        assertTrue(body.contains("Click 'Verify Email'"));
        assertFalse(body.contains("localhost:3000"));
    }

    @Test
    void sendVerificationEmailPropagatesDeliveryFailure() {
        EmailService service = new EmailService(emailClient, "https://resolveit-frontend-swart.vercel.app");
        doThrow(new EmailDeliveryException("Provider down", false))
                .when(emailClient).sendVerificationEmail(anyString(), anyString(), anyLong(), anyString(), anyString());

        assertThrows(
                EmailDeliveryException.class,
                () -> service.sendVerificationEmail("user@example.com", "token", 15)
        );
    }

    @Test
    void sendMessageNotificationPreservesExistingTemplate() {
        EmailService service = new EmailService(emailClient, "https://resolveit-frontend-swart.vercel.app");

        service.sendMessageNotification("admin@example.com", "User", "Please help", "Broken light", 42L, "PUBLIC");

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailClient).sendTextEmail(
                eq("admin@example.com"),
                eq("New PUBLIC Message - Complaint #42"),
                bodyCaptor.capture()
        );

        String body = bodyCaptor.getValue();
        assertTrue(body.contains("You have received a new public message from User"));
        assertTrue(body.contains("Complaint: Broken light"));
        assertTrue(body.contains("Complaint ID: #42"));
        assertTrue(body.contains("Message: Please help"));
        assertTrue(body.contains("ResolveIT Team"));
    }

    @Test
    void sendMessageNotificationSwallowsDeliveryFailure() {
        EmailService service = new EmailService(emailClient, "https://resolveit-frontend-swart.vercel.app");
        doThrow(new EmailDeliveryException("Provider down", false))
                .when(emailClient).sendTextEmail(anyString(), anyString(), anyString());

        assertDoesNotThrow(() ->
                service.sendMessageNotification("admin@example.com", "User", "Hello", "Subject", 1L, "PUBLIC")
        );
    }
}
