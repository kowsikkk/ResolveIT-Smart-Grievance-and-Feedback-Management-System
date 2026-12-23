package org.example.springapp.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NetlifyEmailClientTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private HttpClient httpClient;

    @Mock
    private HttpResponse<String> httpResponse;

    @Test
    void rejectsNonVerificationEmails() {
        NetlifyEmailClient client = new NetlifyEmailClient(
                objectMapper, httpClient,
                "https://resolveit-smtp-test.netlify.app/.netlify/functions/send-verification-email",
                "dummy-secret", Duration.ofSeconds(5)
        );

        EmailDeliveryException ex = assertThrows(
                EmailDeliveryException.class,
                () -> client.sendTextEmail("user@example.com", "Arbitrary", "Body")
        );
        assertTrue(ex.isConfigurationError());
        verifyNoInteractions(httpClient);
    }

    @Test
    void throwsConfigurationErrorWhenRelayUrlOrSecretMissing() {
        NetlifyEmailClient missingUrl = new NetlifyEmailClient(
                objectMapper, httpClient, "", "dummy-secret", Duration.ofSeconds(5)
        );
        assertTrue(assertThrows(
                EmailDeliveryException.class,
                () -> missingUrl.sendVerificationEmail("user@example.com", "tok", 15, "Subj", "Body")
        ).isConfigurationError());

        NetlifyEmailClient missingSecret = new NetlifyEmailClient(
                objectMapper, httpClient,
                "https://resolveit-smtp-test.netlify.app/.netlify/functions/send-verification-email",
                "", Duration.ofSeconds(5)
        );
        assertTrue(assertThrows(
                EmailDeliveryException.class,
                () -> missingSecret.sendVerificationEmail("user@example.com", "tok", 15, "Subj", "Body")
        ).isConfigurationError());
        verifyNoInteractions(httpClient);
    }

    @Test
    @SuppressWarnings("unchecked")
    void postsVerificationPayloadWithRelaySecretHeader() throws Exception {
        when(httpResponse.statusCode()).thenReturn(200);
        when(httpResponse.body()).thenReturn("{\"ok\":true,\"accepted\":true,\"messageId\":\"<m1>\"}");
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(httpResponse);

        NetlifyEmailClient client = new NetlifyEmailClient(
                objectMapper, httpClient,
                "https://resolveit-smtp-test.netlify.app/.netlify/functions/send-verification-email",
                "dummy-relay-secret", Duration.ofSeconds(5)
        );

        assertDoesNotThrow(() ->
                client.sendVerificationEmail("user@example.com", "token-123", 15, "Subject", "Body")
        );

        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(captor.capture(), any(HttpResponse.BodyHandler.class));
        HttpRequest req = captor.getValue();
        assertEquals("POST", req.method());
        assertEquals("https://resolveit-smtp-test.netlify.app/.netlify/functions/send-verification-email", req.uri().toString());
        assertEquals("dummy-relay-secret", req.headers().firstValue("x-email-relay-secret").orElse(""));
    }

    @Test
    @SuppressWarnings("unchecked")
    void mapsAuthAndSmtpErrorsWithoutLeakingSecretsOrTokens() throws Exception {
        when(httpResponse.statusCode()).thenReturn(401);
        when(httpResponse.body()).thenReturn("{\"ok\":false,\"error\":\"Unauthorized\"}");
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(httpResponse);

        NetlifyEmailClient client = new NetlifyEmailClient(
                objectMapper, httpClient,
                "https://resolveit-smtp-test.netlify.app/.netlify/functions/send-verification-email",
                "super-secret-relay", Duration.ofSeconds(5)
        );

        EmailDeliveryException authEx = assertThrows(
                EmailDeliveryException.class,
                () -> client.sendVerificationEmail("user@example.com", "raw-token-xyz", 15, "Subj", "Body")
        );
        assertTrue(authEx.isConfigurationError());
        assertFalse(authEx.getMessage().contains("super-secret-relay"));
        assertFalse(authEx.getMessage().contains("raw-token-xyz"));

        when(httpResponse.statusCode()).thenReturn(502);
        when(httpResponse.body()).thenReturn("{\"ok\":false,\"errorCode\":\"EAUTH\"}");
        EmailDeliveryException smtpEx = assertThrows(
                EmailDeliveryException.class,
                () -> client.sendVerificationEmail("user@example.com", "raw-token-xyz", 15, "Subj", "Body")
        );
        assertFalse(smtpEx.isConfigurationError());
        assertFalse(smtpEx.getMessage().contains("super-secret-relay"));
        assertFalse(smtpEx.getMessage().contains("raw-token-xyz"));
    }
}
