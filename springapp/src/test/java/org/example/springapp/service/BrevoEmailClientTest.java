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
class BrevoEmailClientTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private HttpClient httpClient;

    @Mock
    private HttpResponse<String> httpResponse;

    @Test
    void throwsConfigurationErrorWhenApiKeyMissing() {
        BrevoEmailClient client = new BrevoEmailClient(
                objectMapper, httpClient, "brevo", "",
                "https://api.brevo.com/v3/smtp/email", "sender@example.com",
                "ResolveIT", Duration.ofSeconds(5)
        );

        EmailDeliveryException ex = assertThrows(
                EmailDeliveryException.class,
                () -> client.sendTextEmail("to@example.com", "Subject", "Body")
        );
        assertTrue(ex.isConfigurationError());
        verifyNoInteractions(httpClient);
    }

    @Test
    void throwsConfigurationErrorWhenSenderMissing() {
        BrevoEmailClient client = new BrevoEmailClient(
                objectMapper, httpClient, "brevo", "secret-key",
                "https://api.brevo.com/v3/smtp/email", "",
                "ResolveIT", Duration.ofSeconds(5)
        );

        EmailDeliveryException ex = assertThrows(
                EmailDeliveryException.class,
                () -> client.sendTextEmail("to@example.com", "Subject", "Body")
        );
        assertTrue(ex.isConfigurationError());
        verifyNoInteractions(httpClient);
    }

    @Test
    void throwsConfigurationErrorWhenProviderUnsupported() {
        BrevoEmailClient client = new BrevoEmailClient(
                objectMapper, httpClient, "smtp", "secret-key",
                "https://api.brevo.com/v3/smtp/email", "sender@example.com",
                "ResolveIT", Duration.ofSeconds(5)
        );

        EmailDeliveryException ex = assertThrows(
                EmailDeliveryException.class,
                () -> client.sendTextEmail("to@example.com", "Subject", "Body")
        );
        assertTrue(ex.isConfigurationError());
        verifyNoInteractions(httpClient);
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendsBrevoHttpsRequestSuccessfully() throws Exception {
        when(httpResponse.statusCode()).thenReturn(201);
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(httpResponse);

        BrevoEmailClient client = new BrevoEmailClient(
                objectMapper, httpClient, "brevo", "test-api-key",
                "https://api.brevo.com/v3/smtp/email", "sender@example.com",
                "ResolveIT", Duration.ofSeconds(5)
        );

        assertDoesNotThrow(() -> client.sendTextEmail("user@example.com", "Hello", "Test body"));

        ArgumentCaptor<HttpRequest> requestCaptor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(requestCaptor.capture(), any(HttpResponse.BodyHandler.class));
        HttpRequest req = requestCaptor.getValue();
        assertEquals("POST", req.method());
        assertEquals("https://api.brevo.com/v3/smtp/email", req.uri().toString());
        assertEquals("test-api-key", req.headers().firstValue("api-key").orElse(""));
        assertEquals("application/json", req.headers().firstValue("content-type").orElse(""));
    }

    @Test
    @SuppressWarnings("unchecked")
    void throwsDeliveryErrorOnNon2xxResponseWithoutLeakingSecret() throws Exception {
        when(httpResponse.statusCode()).thenReturn(401);
        when(httpResponse.body()).thenReturn("{\"code\":\"unauthorized\",\"message\":\"Invalid API key\"}");
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(httpResponse);

        BrevoEmailClient client = new BrevoEmailClient(
                objectMapper, httpClient, "brevo", "super-secret-value",
                "https://api.brevo.com/v3/smtp/email", "sender@example.com",
                "ResolveIT", Duration.ofSeconds(5)
        );

        EmailDeliveryException ex = assertThrows(
                EmailDeliveryException.class,
                () -> client.sendTextEmail("user@example.com", "Hello", "Test body")
        );
        assertFalse(ex.isConfigurationError());
        assertTrue(ex.getMessage().contains("401"));
        assertFalse(ex.getMessage().contains("super-secret-value"));
    }
}
