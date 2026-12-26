package org.example.springapp.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class HealthControllerTest {

    @SuppressWarnings("unchecked")
    private ObjectProvider<DataSource> providerReturning(DataSource ds) {
        ObjectProvider<DataSource> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(ds);
        return provider;
    }

    @Test
    void healthReturnsUpWithoutDatabaseCallsOrSensitiveData() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        HealthController controller = new HealthController(providerReturning(dataSource));
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

        try {
            mockMvc.perform(get("/health"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UP"))
                    .andExpect(jsonPath("$.service").value("ResolveIT"))
                    .andExpect(content().string(not(containsString("password"))))
                    .andExpect(content().string(not(containsString("secret"))))
                    .andExpect(content().string(not(containsString("jdbc"))));

            verifyNoInteractions(dataSource);
        } finally {
            controller.shutdownExecutor();
        }
    }

    @Test
    void readyReturns200WhenDatabaseConnectionIsValidAndCachesResult() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.isValid(3)).thenReturn(true);

        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-26T10:00:00Z"), ZoneOffset.UTC);
        HealthController controller = new HealthController(providerReturning(dataSource), fixedClock, 2_000L, 10_000L, 3);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

        try {
            mockMvc.perform(get("/health/ready"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UP"))
                    .andExpect(jsonPath("$.service").value("ResolveIT"))
                    .andExpect(jsonPath("$.database").value("UP"));

            // Second call within TTL must use cache and NOT hit DataSource again
            mockMvc.perform(get("/health/ready"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.database").value("UP"));

            verify(dataSource, times(1)).getConnection();
            verify(connection, times(1)).close();
        } finally {
            controller.shutdownExecutor();
        }
    }

    @Test
    void readyReturns503WithinBoundedTimeoutWhenConnectionAcquisitionHangs() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        Connection connection = mock(Connection.class);
        DataSource dataSource = mock(DataSource.class);
        when(dataSource.getConnection()).thenAnswer(inv -> {
            release.await(2, TimeUnit.SECONDS);
            return connection;
        });

        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-26T10:00:00Z"), ZoneOffset.UTC);
        HealthController controller = new HealthController(providerReturning(dataSource), fixedClock, 150L, 10_000L, 1);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

        long start = System.currentTimeMillis();
        try {
            mockMvc.perform(get("/health/ready"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.status").value("DOWN"))
                    .andExpect(jsonPath("$.database").value("DOWN"));
            long elapsed = System.currentTimeMillis() - start;
            assertTrue(elapsed < 1_500L, "Readiness check should time out promptly, took " + elapsed + "ms");
        } finally {
            release.countDown();
            controller.shutdownExecutor();
        }
    }

    @Test
    void readyReturns503WithoutLeakingExceptionDetailsWhenDatabaseFails() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        when(dataSource.getConnection()).thenThrow(new SQLException("Access denied for user 'secret_user'@'jdbc:mysql://db'"));

        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-26T10:00:00Z"), ZoneOffset.UTC);
        HealthController controller = new HealthController(providerReturning(dataSource), fixedClock, 2_000L, 10_000L, 3);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

        try {
            mockMvc.perform(get("/health/ready"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.status").value("DOWN"))
                    .andExpect(jsonPath("$.database").value("DOWN"))
                    .andExpect(content().string(not(containsString("secret_user"))))
                    .andExpect(content().string(not(containsString("jdbc:mysql"))));
        } finally {
            controller.shutdownExecutor();
        }
    }

    @Test
    void readyReturns503WhenDataSourceIsMissing() throws Exception {
        HealthController controller = new HealthController(providerReturning(null));
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

        try {
            mockMvc.perform(get("/health/ready"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.status").value("DOWN"))
                    .andExpect(jsonPath("$.database").value("UNAVAILABLE"));
        } finally {
            controller.shutdownExecutor();
        }
    }
}
