package org.example.springapp.controller;

import org.example.springapp.dto.UserSummaryDto;
import org.example.springapp.entity.User;
import org.example.springapp.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Optional;

@RestController
@RequestMapping("/api/users")
@CrossOrigin(origins = {
        "http://localhost:3000",
        "https://resolveit-frontend-swart.vercel.app"
})
public class UserController {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @GetMapping("/{id}")
    public ResponseEntity<?> getUserById(@PathVariable Long id, Authentication auth) {
        Optional<User> user = userRepository.findById(id);
        if (user.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        User userData = user.get();
        if (!canViewUser(auth, userData)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new MessageResponse("Forbidden"));
        }
        return ResponseEntity.ok(UserSummaryDto.from(userData));
    }

    @GetMapping("/officers")
    public ResponseEntity<List<UserSummaryDto>> getOfficers() {
        List<UserSummaryDto> officers = userRepository.findByRoleAndActiveTrue("officer").stream()
                .map(UserSummaryDto::from)
                .toList();
        return ResponseEntity.ok(officers);
    }

    @PutMapping("/{id}/profile")
    public ResponseEntity<?> updateProfile(
            @PathVariable Long id,
            @RequestBody ProfileUpdateRequest request,
            Authentication auth
    ) {
        Optional<User> userOpt = userRepository.findById(id);

        if (userOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        User user = userOpt.get();
        if (!isOwnerOrAdmin(auth, user)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new MessageResponse("You are not allowed to modify another user's profile"));
        }

        if (request.username != null && !request.username.equals(user.getUsername())) {
            String trimmedUsername = request.username.trim();
            if (trimmedUsername.isEmpty()) {
                return ResponseEntity.badRequest().body(new MessageResponse("Username cannot be empty"));
            }
            if (userRepository.findByUsername(trimmedUsername).isPresent()) {
                return ResponseEntity.badRequest().body(new MessageResponse("Username already exists"));
            }
            user.setUsername(trimmedUsername);
        }

        if (request.email != null) {
            user.setEmail(request.email.trim());
        }

        userRepository.save(user);
        return ResponseEntity.ok(new MessageResponse("Profile updated successfully"));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<?> resetPassword(@RequestBody PasswordResetRequest request, Authentication auth) {
        if (auth == null || auth.getName() == null || auth.getName().isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new MessageResponse("Authentication required"));
        }
        if (request == null
                || request.currentPassword == null || request.currentPassword.isBlank()
                || request.newPassword == null || request.newPassword.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(new MessageResponse("Current password and new password are required"));
        }

        String username = auth.getName();
        Optional<User> userOpt = userRepository.findByUsername(username);

        if (userOpt.isPresent()) {
            User user = userOpt.get();
            if (passwordEncoder.matches(request.currentPassword, user.getPassword())) {
                user.setPassword(passwordEncoder.encode(request.newPassword));
                userRepository.save(user);
                return ResponseEntity.ok(new MessageResponse("Password updated successfully"));
            }
            return ResponseEntity.badRequest().body(new MessageResponse("Current password is incorrect"));
        }
        return ResponseEntity.notFound().build();
    }

    private boolean isOwnerOrAdmin(Authentication auth, User target) {
        if (auth == null) {
            return false;
        }
        if (target.getUsername().equals(auth.getName())) {
            return true;
        }
        return auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    private boolean canViewUser(Authentication auth, User target) {
        if (isOwnerOrAdmin(auth, target)) {
            return true;
        }
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_OFFICER".equals(a.getAuthority()));
    }

    static class ProfileUpdateRequest {
        public String username;
        public String email;
    }

    static class PasswordResetRequest {
        public String currentPassword;
        public String newPassword;
    }

    static class MessageResponse {
        public String message;

        public MessageResponse(String message) {
            this.message = message;
        }
    }
}