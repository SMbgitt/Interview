package ru.interview.trainer.auth;

import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

@Controller
public class AccountController {

    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping("/login")
    public String login() {
        return "auth/login";
    }

    @GetMapping("/register")
    public String registration(@ModelAttribute("registration") RegistrationForm form) {
        return "auth/register";
    }

    @PostMapping("/register")
    public String register(@Valid @ModelAttribute("registration") RegistrationForm form, BindingResult errors) {
        if (errors.hasErrors()) {
            return "auth/register";
        }

        try {
            accounts.register(form);
        } catch (DataIntegrityViolationException duplicate) {
            errors.reject("registration.duplicate", "Такой логин или адрес электронной почты уже используется");
            return "auth/register";
        }
        return "redirect:/login?registered";
    }
}
