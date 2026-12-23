package org.example.springapp.service;

public class EmailDeliveryException extends RuntimeException {

    private final boolean configurationError;

    public EmailDeliveryException(String message, boolean configurationError) {
        super(message);
        this.configurationError = configurationError;
    }

    public EmailDeliveryException(String message, boolean configurationError, Throwable cause) {
        super(message, cause);
        this.configurationError = configurationError;
    }

    public boolean isConfigurationError() {
        return configurationError;
    }
}
