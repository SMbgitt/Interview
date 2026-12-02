package ru.interview.trainer.auth;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

/** Loads accounts for authentication and account creation. */
public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {

    Optional<UserAccount> findByUsername(String username);
}
