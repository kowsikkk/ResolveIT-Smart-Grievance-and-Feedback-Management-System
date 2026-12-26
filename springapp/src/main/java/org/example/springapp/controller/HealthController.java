package org.example.springapp.controller;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@RestController
@CrossOrigin(
        origins = {
                "http://localhost:3000",
                "https://resolveit-frontend-swart.vercel.app"
        },
        methods = {
                RequestMethod.GET,
                RequestMethod.OPTIONS
        }
)
public class HealthController {

    private static final String SERVICE_NAME = "ResolveIT";
    private static final int DEFAULT_IS_VALID_TIMEOUT_SECONDS = 3;
    private static final long DEFAULT_CHECK_TIMEOUT_MS = 5_000L;
    private static final long DEFAULT_CACHE_TTL_MS = 10_000L;

    private final ObjectProvider<DataSource> dataSourceProvider;
    private final Clock clock;
    private final long checkTimeoutMs;
    private final long cacheTtlMs;
    private final int isValidTimeoutSeconds;
    private final ExecutorService dbCheckExecutor;
    private final AtomicReference<CachedReadiness> cachedReadiness = new AtomicReference<>();

    @Autowired
    public HealthController(ObjectProvider<DataSource> dataSourceProvider) {
        this(
                dataSourceProvider,
                Clock.systemUTC(),
                DEFAULT_CHECK_TIMEOUT_MS,
                DEFAULT_CACHE_TTL_MS,
                DEFAULT_IS_VALID_TIMEOUT_SECONDS
        );
    }

    HealthController(
            ObjectProvider<DataSource> dataSourceProvider,
            Clock clock,
            long checkTimeoutMs,
            long cacheTtlMs,
            int isValidTimeoutSeconds
    ) {
        this.dataSourceProvider = dataSourceProvider;
        this.clock = clock;
        this.checkTimeoutMs = checkTimeoutMs;
        this.cacheTtlMs = cacheTtlMs;
        this.isValidTimeoutSeconds = isValidTimeoutSeconds;
        this.dbCheckExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "resolveit-db-readiness");
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * Lightweight liveness endpoint for Render health checks and initial wake-up probes.
     * Intentionally performs no database queries or external network calls.
     */
    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of(
                "status", "UP",
                "service", SERVICE_NAME
        ));
    }

    /**
     * Bounded, short-cached database readiness endpoint.
     * Bounds BOTH connection acquisition (via Future timeout) and Connection.isValid().
     * Never exposes credentials, JDBC URLs, or internal exception details.
     */
    @GetMapping("/health/ready")
    public ResponseEntity<Map<String, String>> ready() {
        Instant now = clock.instant();
        CachedReadiness cached = cachedReadiness.get();
        if (cached != null && now.isBefore(cached.expiresAt())) {
            return ResponseEntity.status(cached.status()).body(cached.body());
        }

        DataSource dataSource = dataSourceProvider.getIfAvailable();
        if (dataSource == null) {
            return cacheAndRespond(HttpStatus.SERVICE_UNAVAILABLE, Map.of(
                    "status", "DOWN",
                    "service", SERVICE_NAME,
                    "database", "UNAVAILABLE"
            ));
        }

        boolean dbUp = checkDatabaseWithBoundedTimeout(dataSource);
        if (dbUp) {
            return cacheAndRespond(HttpStatus.OK, Map.of(
                    "status", "UP",
                    "service", SERVICE_NAME,
                    "database", "UP"
            ));
        }

        return cacheAndRespond(HttpStatus.SERVICE_UNAVAILABLE, Map.of(
                "status", "DOWN",
                "service", SERVICE_NAME,
                "database", "DOWN"
        ));
    }

    private boolean checkDatabaseWithBoundedTimeout(DataSource dataSource) {
        AtomicBoolean timedOut = new AtomicBoolean(false);
        Future<Boolean> future;
        try {
            future = dbCheckExecutor.submit(() -> {
                Connection connection = null;
                try {
                    connection = dataSource.getConnection();
                    if (timedOut.get()) {
                        return false;
                    }
                    return connection.isValid(isValidTimeoutSeconds);
                } catch (Exception ignored) {
                    return false;
                } finally {
                    if (connection != null) {
                        try {
                            connection.close();
                        } catch (Exception ignored) {
                            // Ignore close errors during readiness check.
                        }
                    }
                }
            });
        } catch (RejectedExecutionException ignored) {
            return false;
        }

        try {
            return Boolean.TRUE.equals(future.get(checkTimeoutMs, TimeUnit.MILLISECONDS));
        } catch (TimeoutException e) {
            timedOut.set(true);
            future.cancel(true);
            return false;
        } catch (InterruptedException e) {
            timedOut.set(true);
            future.cancel(true);
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException e) {
            return false;
        }
    }

    private ResponseEntity<Map<String, String>> cacheAndRespond(HttpStatus status, Map<String, String> body) {
        long ttlMs = status.is2xxSuccessful() ? cacheTtlMs : Math.min(cacheTtlMs, 3_000L);
        Instant expiresAt = clock.instant().plusMillis(ttlMs);
        cachedReadiness.set(new CachedReadiness(status, body, expiresAt));
        return ResponseEntity.status(status).body(body);
    }

    @PreDestroy
    void shutdownExecutor() {
        dbCheckExecutor.shutdownNow();
    }

    private record CachedReadiness(HttpStatus status, Map<String, String> body, Instant expiresAt) {}
}
