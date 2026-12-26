package org.example.springapp.dto;

import org.example.springapp.entity.User;

import java.time.Instant;

/**
 * Safe public user representation that excludes credentials and internal fields.
 */
public record UserSummaryDto(
        Long id,
        String username,
        String email,
        String role,
        boolean active,
        Instant deletedAt
) {
    public static UserSummaryDto from(User user) {
        return new UserSummaryDto(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getRole(),
                user.isActive(),
                user.getDeletedAt()
        );
    }
}
