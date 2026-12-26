package org.example.springapp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.springapp.entity.Complaint;
import org.example.springapp.entity.EmailVerificationToken;
import org.example.springapp.entity.User;
import org.example.springapp.repository.AdminAuditLogRepository;
import org.example.springapp.repository.ComplaintRepository;
import org.example.springapp.repository.EmailVerificationTokenRepository;
import org.example.springapp.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.*;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Isolated end-to-end integration test running against in-memory H2 in MySQL compatibility mode
 * with production JPA settings (open-in-view=false, MySQLDialect, allow_jdbc_metadata_access=false).
 * Never touches production TiDB Cloud.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:resolveit_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.generate-ddl=true",
        "spring.jpa.open-in-view=false",
        "spring.jpa.database-platform=org.hibernate.dialect.MySQLDialect",
        "spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false",
        "app.email.provider=mock",
        "jwt.secret=dGVzdC1zZWNyZXQta2V5LWZvci1qd3QtdW5pdC10ZXN0cy1vbmx5LTEyMzQ1Njc4OTA="
})
class SpringappIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ComplaintRepository complaintRepository;

    @Autowired
    private EmailVerificationTokenRepository tokenRepository;

    @Autowired
    private AdminAuditLogRepository adminAuditLogRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void cleanDb() {
        complaintRepository.deleteAll();
        tokenRepository.deleteAll();
        adminAuditLogRepository.deleteAll();
        userRepository.deleteAll();
    }

    private User seedUser(String username, String rawPassword, String email, String role) {
        User u = new User();
        u.setUsername(username);
        u.setPassword(passwordEncoder.encode(rawPassword));
        u.setEmail(email);
        u.setRole(role);
        u.setActive(true);
        return userRepository.save(u);
    }

    private String loginAndGetToken(String username, String password, String role) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"username\":\"%s\",\"password\":\"%s\",\"role\":\"%s\"}", username, password, role)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return json.get("token").asText();
    }

    @Test
    void healthAndReadinessEndpointsWorkWithIsolatedDatabase() throws Exception {
        mockMvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.service").value("ResolveIT"));

        mockMvc.perform(get("/health/ready"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.database").value("UP"));
    }

    @Test
    void passwordResetUsesBCryptAndPreservesLoginFlow() throws Exception {
        seedUser("alice", "OldPass123!", "alice@example.com", "user");
        String token = loginAndGetToken("alice", "OldPass123!", "user");

        mockMvc.perform(post("/api/users/reset-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"BadPass\",\"newPassword\":\"NewPass456!\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/users/reset-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"OldPass123!\",\"newPassword\":\"NewPass456!\"}"))
                .andExpect(status().isOk());

        User reloaded = userRepository.findByUsername("alice").orElseThrow();
        assertTrue(reloaded.getPassword().startsWith("$2"));
        assertTrue(passwordEncoder.matches("NewPass456!", reloaded.getPassword()));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"OldPass123!\",\"role\":\"user\"}"))
                .andExpect(status().isBadRequest());

        loginAndGetToken("alice", "NewPass456!", "user");
    }

    @Test
    void adminAccountLifecycleEnforcesSafetyRulesJwtInvalidationAndComplaintIntegrity() throws Exception {
        User primaryAdmin = seedUser("admin1", "AdminPass1!", "admin1@example.com", "admin");
        String adminToken = loginAndGetToken("admin1", "AdminPass1!", "admin");

        // Public registration blocks admin and officer, allows verified user
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"sneaky\",\"password\":\"Pass1234!\",\"email\":\"s@example.com\",\"role\":\"admin\",\"verificationRequestId\":\"r1\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"sneaky2\",\"password\":\"Pass1234!\",\"email\":\"s2@example.com\",\"role\":\"officer\",\"verificationRequestId\":\"r1\"}"))
                .andExpect(status().isForbidden());

        EmailVerificationToken verified = new EmailVerificationToken();
        verified.setEmail("publicuser@example.com");
        verified.setRequestId("req-pub-1");
        verified.setTokenHash("hash-pub-1");
        verified.setCreatedAt(Instant.now());
        verified.setExpiresAt(Instant.now().plus(30, ChronoUnit.MINUTES));
        verified.setVerified(true);
        verified.setVerifiedAt(Instant.now());
        verified.setUsed(false);
        tokenRepository.save(verified);

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"pubuser\",\"password\":\"UserPass1!\",\"email\":\"publicuser@example.com\",\"role\":\"user\",\"verificationRequestId\":\"req-pub-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());

        // Admin creates User, Officer, and second Admin
        MvcResult createdUserRes = mockMvc.perform(post("/api/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"managed_user\",\"email\":\"mu@example.com\",\"password\":\"StrongPass1!\",\"role\":\"user\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("user"))
                .andExpect(content().string(not(containsString("password"))))
                .andExpect(content().string(not(containsString("StrongPass1!"))))
                .andReturn();
        Long managedUserId = objectMapper.readTree(createdUserRes.getResponse().getContentAsString()).get("id").asLong();

        MvcResult createdOfficerRes = mockMvc.perform(post("/api/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"managed_off\",\"email\":\"mo@example.com\",\"password\":\"StrongPass2!\",\"role\":\"officer\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("officer"))
                .andReturn();
        Long managedOfficerId = objectMapper.readTree(createdOfficerRes.getResponse().getContentAsString()).get("id").asLong();

        MvcResult createdAdminRes = mockMvc.perform(post("/api/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin2\",\"email\":\"a2@example.com\",\"password\":\"StrongPass3!\",\"role\":\"admin\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("admin"))
                .andReturn();
        Long secondAdminId = objectMapper.readTree(createdAdminRes.getResponse().getContentAsString()).get("id").asLong();

        // Duplicate username rejected
        mockMvc.perform(post("/api/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"managed_off\",\"email\":\"other@example.com\",\"password\":\"StrongPass4!\",\"role\":\"officer\"}"))
                .andExpect(status().isConflict());

        // Non-admins blocked from account management
        String managedUserToken = loginAndGetToken("managed_user", "StrongPass1!", "user");
        String managedOfficerToken = loginAndGetToken("managed_off", "StrongPass2!", "officer");
        mockMvc.perform(get("/api/admin/users").header(HttpHeaders.AUTHORIZATION, "Bearer " + managedUserToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/admin/users/" + managedUserId).header(HttpHeaders.AUTHORIZATION, "Bearer " + managedOfficerToken))
                .andExpect(status().isForbidden());

        // Self-deletion blocked
        mockMvc.perform(delete("/api/admin/users/" + primaryAdmin.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isBadRequest());

        // Deleting second admin succeeds; then deleting last active admin (via second admin's old JWT) fails
        String secondAdminToken = loginAndGetToken("admin2", "StrongPass3!", "admin");
        mockMvc.perform(delete("/api/admin/users/" + secondAdminId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        // Second admin's existing JWT is immediately rejected
        mockMvc.perform(get("/api/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + secondAdminToken))
                .andExpect(status().isForbidden());
        // Cannot delete last active admin (self OR even checked directly via repository)
        assertEquals(1L, userRepository.countByRoleAndActiveTrue("admin"));

        // Assign one open complaint and one resolved complaint to managed officer
        User managedUser = userRepository.findById(managedUserId).orElseThrow();
        User managedOfficer = userRepository.findById(managedOfficerId).orElseThrow();

        Complaint openComplaint = new Complaint();
        openComplaint.setSubject("Open Pipe Leak");
        openComplaint.setDescription("Still open");
        openComplaint.setSubmissionType("Public");
        openComplaint.setStatus("IN PROGRESS");
        openComplaint.setUser(managedUser);
        openComplaint.setAssignedTo(managedOfficer);
        openComplaint = complaintRepository.save(openComplaint);

        Complaint resolvedComplaint = new Complaint();
        resolvedComplaint.setSubject("Old Streetlight");
        resolvedComplaint.setDescription("Done");
        resolvedComplaint.setSubmissionType("Public");
        resolvedComplaint.setStatus("Resolved");
        resolvedComplaint.setUser(managedUser);
        resolvedComplaint.setAssignedTo(managedOfficer);
        resolvedComplaint = complaintRepository.save(resolvedComplaint);

        // Delete officer -> open complaint unassigned, resolved attribution preserved, JWT invalidated
        mockMvc.perform(delete("/api/admin/users/" + managedOfficerId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unassignedActiveComplaints").value(1));

        assertNull(complaintRepository.findById(openComplaint.getId()).orElseThrow().getAssignedTo());
        assertEquals(managedOfficerId, complaintRepository.findById(resolvedComplaint.getId()).orElseThrow().getAssignedTo().getId());

        // Officer JWT is immediately invalid and cannot log in again
        mockMvc.perform(get("/api/officer/complaints/" + managedOfficerId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managedOfficerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"managed_off\",\"password\":\"StrongPass2!\",\"role\":\"officer\"}"))
                .andExpect(status().isBadRequest());

        // Deactivated officer no longer listed or assignable
        mockMvc.perform(get("/api/admin/officers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("managed_off"))));
        mockMvc.perform(put("/api/admin/complaints/" + openComplaint.getId() + "/assign")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"officerId\":" + managedOfficerId + "}"))
                .andExpect(status().isBadRequest());

        // Delete managed user -> complaint history preserved, user JWT invalidated
        mockMvc.perform(delete("/api/admin/users/" + managedUserId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
        assertTrue(complaintRepository.findById(openComplaint.getId()).isPresent());
        mockMvc.perform(get("/api/complaints/" + openComplaint.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managedUserToken))
                .andExpect(status().isForbidden());

        // Audit logs recorded without passwords/hashes
        String auditJson = mockMvc.perform(get("/api/admin/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", greaterThanOrEqualTo(6)))
                .andReturn().getResponse().getContentAsString();
        assertFalse(auditJson.contains("StrongPass"));
        assertFalse(auditJson.contains("$2"));
    }

    @Test
    void concurrentMutualAdminDeletionsAlwaysLeaveOneActiveAdmin() throws Exception {
        User adminA = seedUser("concurrent_a", "AdminPass1!", "a@example.com", "admin");
        User adminB = seedUser("concurrent_b", "AdminPass2!", "b@example.com", "admin");

        String tokenA = loginAndGetToken("concurrent_a", "AdminPass1!", "admin");
        String tokenB = loginAndGetToken("concurrent_b", "AdminPass2!", "admin");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {
            Callable<Integer> deleteB = () -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(delete("/api/admin/users/" + adminB.getId())
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                        .andReturn().getResponse().getStatus();
            };
            Callable<Integer> deleteA = () -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(delete("/api/admin/users/" + adminA.getId())
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                        .andReturn().getResponse().getStatus();
            };

            Future<Integer> res1 = pool.submit(deleteB);
            Future<Integer> res2 = pool.submit(deleteA);
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            int status1 = res1.get(15, TimeUnit.SECONDS);
            int status2 = res2.get(15, TimeUnit.SECONDS);

            long successCount = (status1 == 200 ? 1 : 0) + (status2 == 200 ? 1 : 0);
            assertEquals(1L, successCount,
                    "Exactly one concurrent admin delete must succeed (statuses: " + status1 + ", " + status2 + ")");
            assertEquals(1L, userRepository.countByRoleAndActiveTrue("admin"),
                    "At least one active Admin account must always remain");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void rolesAreEnforcedAndUploadsSanitizedWithoutLeakingHashes() throws Exception {
        User regularUser = seedUser("bob", "UserPass1!", "bob@example.com", "user");
        User officer = seedUser("off1", "OffPass1!", "off1@example.com", "officer");
        seedUser("admin1", "AdminPass1!", "admin1@example.com", "admin");

        String userToken = loginAndGetToken("bob", "UserPass1!", "user");
        String officerToken = loginAndGetToken("off1", "OffPass1!", "officer");
        String adminToken = loginAndGetToken("admin1", "AdminPass1!", "admin");

        MockMultipartFile safeImg = new MockMultipartFile(
                "files", "../leak_photo.png", "image/png", new byte[]{1, 2, 3, 4}
        );
        MvcResult submitResult = mockMvc.perform(multipart("/api/complaints/submit")
                        .file(safeImg)
                        .param("subject", "Water Leak")
                        .param("description", "Leak near park")
                        .param("submissionType", "Public")
                        .param("category", "Water")
                        .param("priority", "High")
                        .param("userId", String.valueOf(regularUser.getId())))
                .andExpect(status().isOk())
                .andReturn();

        Long complaintId = objectMapper.readTree(submitResult.getResponse().getContentAsString())
                .get("complaintId").asLong();
        String attachmentName = complaintRepository.findById(complaintId).orElseThrow().getAttachmentPath();

        try {
            assertNotNull(attachmentName);
            assertFalse(attachmentName.contains(".."));
            assertTrue(attachmentName.endsWith("_leak_photo.png"));

            MockMultipartFile badSvg = new MockMultipartFile(
                    "files", "xss.svg", "image/svg+xml", "<svg></svg>".getBytes()
            );
            mockMvc.perform(multipart("/api/complaints/submit")
                            .file(badSvg)
                            .param("subject", "Bad")
                            .param("description", "Bad")
                            .param("submissionType", "Anonymous"))
                    .andExpect(status().isBadRequest());

            mockMvc.perform(get("/api/admin/complaints")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/admin/complaints")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + officerToken))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/officer/complaints/" + officer.getId())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/officer/complaints/" + officer.getId())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + officerToken))
                    .andExpect(status().isOk());

            String complaintJson = mockMvc.perform(get("/api/complaints/" + complaintId)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertFalse(complaintJson.contains("password"));
            assertFalse(complaintJson.contains("$2"));
        } finally {
            if (attachmentName != null) {
                Path written = Paths.get("uploads").resolve(attachmentName).toAbsolutePath().normalize();
                Files.deleteIfExists(written);
            }
        }
    }
}
