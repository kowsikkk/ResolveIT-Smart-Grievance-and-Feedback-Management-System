package org.example.springapp.config;

import org.example.springapp.controller.AdminController;
import org.example.springapp.controller.ComplaintController;
import org.example.springapp.controller.HealthController;
import org.example.springapp.controller.OfficerController;
import org.example.springapp.entity.User;
import org.example.springapp.filter.JwtAuthenticationFilter;
import org.example.springapp.repository.AdminAuditLogRepository;
import org.example.springapp.repository.ComplaintRepository;
import org.example.springapp.repository.UserRepository;
import org.example.springapp.service.EmailVerificationService;
import org.example.springapp.util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {
        HealthController.class,
        ComplaintController.class,
        AdminController.class,
        OfficerController.class
})
@Import({SecurityConfig.class, JwtAuthenticationFilter.class, JwtUtil.class})
@TestPropertySource(properties = {
        "jwt.secret=dGVzdC1zZWNyZXQta2V5LWZvci1qd3QtdW5pdC10ZXN0cy1vbmx5LTEyMzQ1Njc4OTA="
})
class SecurityConfigCorsTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtUtil jwtUtil;

    @MockitoBean
    private ComplaintRepository complaintRepository;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private AdminAuditLogRepository adminAuditLogRepository;

    @MockitoBean
    private EmailVerificationService emailVerificationService;

    @MockitoBean
    private DataSource dataSource;

    private User activeUser(Long id, String username, String role) {
        User u = new User();
        u.setId(id);
        u.setUsername(username);
        u.setEmail(username + "@example.com");
        u.setPassword("$2a$10$doNotLeakHash");
        u.setRole(role);
        u.setActive(true);
        return u;
    }

    @Test
    void healthEndpointIsPublicAndDoesNotRequireJwt() throws Exception {
        mockMvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("UP")))
                .andExpect(jsonPath("$.service", is("ResolveIT")));
    }

    @Test
    void readinessEndpointIsPublicAndChecksDatabase() throws Exception {
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.isValid(3)).thenReturn(true);

        mockMvc.perform(get("/health/ready"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("UP")))
                .andExpect(jsonPath("$.database", is("UP")));
    }

    @Test
    void protectedComplaintEndpointStillRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/complaints/1"))
                .andExpect(status().isForbidden());
    }

    @Test
    void roleBasedAuthorizationEnforcedOnAdminAndOfficerEndpoints() throws Exception {
        User alice = activeUser(1L, "alice", "user");
        User officer = activeUser(2L, "off1", "officer");
        User admin = activeUser(3L, "boss", "admin");

        String userToken = jwtUtil.generateToken("alice", "user");
        String officerToken = jwtUtil.generateToken("off1", "officer");
        String adminToken = jwtUtil.generateToken("boss", "admin");

        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(alice));
        when(userRepository.findByUsername("off1")).thenReturn(Optional.of(officer));
        when(userRepository.findByUsername("boss")).thenReturn(Optional.of(admin));
        when(userRepository.findByRoleAndActiveTrue("officer")).thenReturn(List.of(officer));
        when(complaintRepository.findByAssignedToId(2L)).thenReturn(List.of());

        // Regular user blocked from all admin/officer endpoints including account management
        mockMvc.perform(get("/api/admin/officers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/admin/users/2")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/officer/complaints/2")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
                .andExpect(status().isForbidden());

        // Officer blocked from admin & account management, allowed on officer endpoints
        mockMvc.perform(get("/api/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + officerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/officer/complaints/2")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + officerToken))
                .andExpect(status().isOk());

        // Admin allowed on both admin and officer endpoints, and no password hash leaked
        mockMvc.perform(get("/api/admin/officers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].username", is("off1")))
                .andExpect(content().string(not(containsString("password"))))
                .andExpect(content().string(not(containsString("doNotLeakHash"))));
        mockMvc.perform(get("/api/officer/complaints/2")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    @Test
    void deactivatedUserJwtIsImmediatelyRejected() throws Exception {
        User deleted = activeUser(9L, "gone", "admin");
        deleted.setActive(false);

        String oldToken = jwtUtil.generateToken("gone", "admin");
        when(userRepository.findByUsername("gone")).thenReturn(Optional.of(deleted));

        mockMvc.perform(get("/api/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + oldToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void vercelOriginPreflightSucceedsForHealthAndComplaintSubmit() throws Exception {
        mockMvc.perform(options("/health")
                        .header(HttpHeaders.ORIGIN, "https://resolveit-frontend-swart.vercel.app")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN,
                        "https://resolveit-frontend-swart.vercel.app"));

        mockMvc.perform(options("/api/complaints/submit")
                        .header(HttpHeaders.ORIGIN, "https://resolveit-frontend-swart.vercel.app")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN,
                        "https://resolveit-frontend-swart.vercel.app"));
    }

    @Test
    void localhostOriginPreflightSucceedsWithAuthorizationHeader() throws Exception {
        mockMvc.perform(options("/api/complaints/1")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PUT")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN,
                        "http://localhost:3000"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
    }

    @Test
    void invalidOriginIsRejectedByCors() throws Exception {
        mockMvc.perform(options("/health")
                        .header(HttpHeaders.ORIGIN, "https://evil.example.com")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }
}
