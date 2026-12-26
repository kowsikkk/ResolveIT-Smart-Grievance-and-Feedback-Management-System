package org.example.springapp.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Data;
import lombok.ToString;

import java.time.Instant;

@Entity
@Table(name = "users")
@Data
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @Column(unique = true, nullable = false)
    private String username;
    
    @JsonIgnore
    @ToString.Exclude
    @Column(nullable = false)
    private String password;
    
    @Column
    private String email;
    
    @Column(nullable = false)
    private String role = "user";

    @Column(nullable = false, columnDefinition = "TINYINT(1)")
    private boolean active = true;

    @Column(name = "deleted_at", columnDefinition = "DATETIME(6)")
    private Instant deletedAt;
}