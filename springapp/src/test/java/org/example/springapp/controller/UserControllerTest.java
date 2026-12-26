package org.example.springapp.controller;

import org.example.springapp.entity.User;
import org.example.springapp.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class UserControllerTest {

    private MockMvc mockMvc;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private UserController userController;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(userController, "passwordEncoder", passwordEncoder);
        mockMvc = MockMvcBuilders.standaloneSetup(userController).build();
    }

    @Test
    void resetPasswordUsesBCryptAndRejectsWrongCurrentPassword() throws Exception {
        User user = new User();
        user.setId(5L);
        user.setUsername("alice");
        user.setPassword(passwordEncoder.encode("OldPass123!"));
        user.setRole("user");

        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(user));
        var auth = new UsernamePasswordAuthenticationToken(
                "alice", null, List.of(new SimpleGrantedAuthority("ROLE_USER"))
        );

        mockMvc.perform(post("/api/users/reset-password")
                        .principal(auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"WrongPass!\",\"newPassword\":\"NewPass456!\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Current password is incorrect"));

        verify(userRepository, never()).save(any());

        mockMvc.perform(post("/api/users/reset-password")
                        .principal(auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"OldPass123!\",\"newPassword\":\"NewPass456!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Password updated successfully"));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        String savedHash = captor.getValue().getPassword();
        assertNotEquals("NewPass456!", savedHash);
        assertTrue(savedHash.startsWith("$2"));
        assertTrue(passwordEncoder.matches("NewPass456!", savedHash));
    }

    @Test
    void getOfficersExcludesPasswordHash() throws Exception {
        User officer = new User();
        officer.setId(2L);
        officer.setUsername("officer1");
        officer.setEmail("officer1@example.com");
        officer.setPassword("$2a$10$supersecrethashvalue");
        officer.setRole("officer");

        when(userRepository.findByRoleAndActiveTrue("officer")).thenReturn(List.of(officer));

        mockMvc.perform(get("/api/users/officers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].username").value("officer1"))
                .andExpect(content().string(not(containsString("password"))))
                .andExpect(content().string(not(containsString("supersecrethashvalue"))));
    }

    @Test
    void updateProfileBlocksModifyingAnotherUsersProfile() throws Exception {
        User target = new User();
        target.setId(10L);
        target.setUsername("victim");
        target.setEmail("victim@example.com");
        target.setPassword(passwordEncoder.encode("pw"));
        target.setRole("user");

        when(userRepository.findById(10L)).thenReturn(Optional.of(target));
        var otherAuth = new UsernamePasswordAuthenticationToken(
                "attacker", null, List.of(new SimpleGrantedAuthority("ROLE_USER"))
        );

        mockMvc.perform(put("/api/users/10/profile")
                        .principal(otherAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"hacked@example.com\"}"))
                .andExpect(status().isForbidden());

        verify(userRepository, never()).save(any());
    }
}
