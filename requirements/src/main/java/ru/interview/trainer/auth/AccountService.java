package ru.interview.trainer.auth;

import java.util.Locale;

import jakarta.validation.Valid;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
public class AccountService implements UserDetailsService {

    private final UserAccountRepository accounts;
    private final PasswordEncoder passwords;

    public AccountService(UserAccountRepository accounts, PasswordEncoder passwords) {
        this.accounts = accounts;
        this.passwords = passwords;
    }

    @Transactional
    public void register(@Valid RegistrationForm form) {
        create(form, UserAccount.Role.USER);
    }

    @Transactional
    public void initializeAdministrator(@Valid RegistrationForm form) {
        var existing = accounts.findByUsername(form.username());
        if (existing.isEmpty()) {
            create(form, UserAccount.Role.ADMIN);
        } else if (existing.get().getRole() != UserAccount.Role.ADMIN) {
            throw new IllegalStateException("Логин начального администратора занят обычным аккаунтом");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) {
        UserAccount account = accounts.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("Аккаунт не найден"));
        return User.withUsername(account.getUsername())
                .password(account.getPasswordHash())
                .roles(account.getRole().name())
                .build();
    }

    @Transactional(readOnly = true)
    public Long accountId(String username) {
        return accounts.findByUsername(username).map(UserAccount::getId)
                .orElseThrow(() -> new UsernameNotFoundException("Аккаунт не найден"));
    }

    private void create(RegistrationForm form, UserAccount.Role role) {
        accounts.saveAndFlush(new UserAccount(form.username(), form.email().toLowerCase(Locale.ROOT),
                passwords.encode(form.password()), role));
    }
}
