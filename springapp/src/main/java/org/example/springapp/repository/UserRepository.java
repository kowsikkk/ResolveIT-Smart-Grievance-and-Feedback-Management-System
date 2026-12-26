package org.example.springapp.repository;

import jakarta.persistence.LockModeType;
import org.example.springapp.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import java.util.Optional;
import java.util.List;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByUsername(String username);
    List<User> findByRole(String role);
    List<User> findByRoleAndActiveTrue(String role);
    long countByRoleAndActiveTrue(String role);
    List<User> findAllByOrderByActiveDescRoleAscUsernameAsc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE LOWER(u.role) = 'admin' AND u.active = true ORDER BY u.id ASC")
    List<User> findActiveAdminsForUpdate();
}