package org.example.springapp.service;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class MockEmailClientTest {

    @Test
    void rejectsMockDeliveryOutsideLocalDevOrTestProfiles() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        MockEmailClient client = new MockEmailClient(env);

        EmailDeliveryException ex = assertThrows(
                EmailDeliveryException.class,
                () -> client.sendTextEmail("user@example.com", "Verify", "Body")
        );
        assertTrue(ex.isConfigurationError());
        assertTrue(client.getSentEmails().isEmpty());
    }

    @Test
    void rejectsMockDeliveryWhenNoProfileIsActive() {
        MockEnvironment env = new MockEnvironment();
        MockEmailClient client = new MockEmailClient(env);

        EmailDeliveryException ex = assertThrows(
                EmailDeliveryException.class,
                () -> client.sendTextEmail("user@example.com", "Verify", "Body")
        );
        assertTrue(ex.isConfigurationError());
        assertTrue(client.getSentEmails().isEmpty());
    }

    @Test
    void capturesEmailsInLocalProfileAndSupportsFailureSimulation() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("local");
        MockEmailClient client = new MockEmailClient(env);

        client.sendTextEmail("user@example.com", "Email Verification - ResolveIT", "http://localhost:3000/verify-email?token=t1");
        assertEquals(1, client.getSentEmails().size());
        assertEquals("user@example.com", client.getSentEmails().get(0).toEmail());

        client.setSimulateFailure(true);
        EmailDeliveryException ex = assertThrows(
                EmailDeliveryException.class,
                () -> client.sendTextEmail("user@example.com", "Retry", "Body")
        );
        assertFalse(ex.isConfigurationError());
        assertEquals(1, client.getSentEmails().size());

        client.clear();
        assertTrue(client.getSentEmails().isEmpty());
    }
}
