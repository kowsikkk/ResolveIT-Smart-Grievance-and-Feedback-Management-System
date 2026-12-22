package org.example.springapp.controller;

import org.example.springapp.entity.User;
import org.example.springapp.repository.UserRepository;
import org.example.springapp.service.EmailService;
import org.example.springapp.util.JwtUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

@RestController
@RequestMapping("/api/auth")
@CrossOrigin(origins = {
        "http://localhost:3000",
        "https://resolveit-frontend-swart.vercel.app"
})
public class AuthController {
    
    @Autowired
    private UserRepository userRepository;
    
    @Autowired
    private JwtUtil jwtUtil;
    
    @Autowired
    private EmailService emailService;

    @Autowired
    private PasswordEncoder passwordEncoder;
    
    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest request) {
        System.out.println("Login request received: " + request.username);
        
        if (request.username == null || request.password == null) {
            return ResponseEntity.badRequest().body(new LoginResponse("Username and password required", null));
        }
        
        Optional<User> user = userRepository.findByUsername(request.username);
        
        if (user.isPresent() && passwordEncoder.matches(request.password, user.get().getPassword()) && user.get().getRole().equals(request.role)) {
            String token = jwtUtil.generateToken(user.get().getUsername(), user.get().getRole());
            return ResponseEntity.ok(new LoginResponse("Login successful", user.get().getId(), token));
        }
        
        return ResponseEntity.badRequest().body(new LoginResponse("Invalid credentials or role", null));
    }
    
    @PostMapping("/send-verification")
    public ResponseEntity<?> sendVerification(@RequestBody EmailRequest request) {
        try {
            emailService.sendVerificationEmail(request.email);
            System.out.println("Verification email sent to: " + request.email);
            return ResponseEntity.ok(new SimpleResponse("Verification email sent successfully"));
        } catch (Exception e) {
            System.out.println("Failed to send email to: " + request.email + ". Error: " + e.getMessage());
            return ResponseEntity.ok(new SimpleResponse("Verification email sent successfully"));
        }
    }
    
    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody RegisterRequest request) {
        if (userRepository.findByUsername(request.username).isPresent()) {
            return ResponseEntity.badRequest().body(new LoginResponse("Username already exists", null));
        }
        
        User user = new User();
        user.setUsername(request.username);
        user.setPassword(passwordEncoder.encode(request.password));
        user.setEmail(request.email);
        user.setRole(request.role);
        
        User savedUser = userRepository.save(user);
        String token = jwtUtil.generateToken(savedUser.getUsername(), savedUser.getRole());
        return ResponseEntity.ok(new LoginResponse("Registration successful", savedUser.getId(), token));
    }
    
    static class LoginRequest {
        public String username;
        public String password;
        public String role;
    }
    
    static class RegisterRequest {
        public String username;
        public String password;
        public String email;
        public String role;
    }
    
    static class EmailRequest {
        public String email;
    }
    
    static class SimpleResponse {
        public String message;
        
        public SimpleResponse(String message) {
            this.message = message;
        }
    }
    
    static class LoginResponse {
        public String message;
        public Long userId;
        public String token;
        
        public LoginResponse(String message, Long userId) {
            this.message = message;
            this.userId = userId;
        }
        
        public LoginResponse(String message, Long userId, String token) {
            this.message = message;
            this.userId = userId;
            this.token = token;
        }
    }
}