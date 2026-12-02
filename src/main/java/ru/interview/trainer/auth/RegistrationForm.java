package ru.interview.trainer.auth;

import java.nio.charset.StandardCharsets;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegistrationForm(
        @NotBlank(message = "Введите логин")
        @Pattern(regexp = "[A-Za-z0-9._-]{3,100}",
                message = "Логин должен содержать 3–100 латинских букв, цифр, точек, дефисов или подчёркиваний")
        String username,
        @NotBlank(message = "Введите электронную почту")
        @Email(message = "Проверьте адрес электронной почты")
        @Size(max = 254, message = "Адрес слишком длинный")
        String email,
        @NotBlank(message = "Введите пароль")
        @Size(min = 8, max = 72, message = "Пароль должен содержать от 8 до 72 символов")
        String password) {

    @AssertTrue(message = "Пароль должен занимать не более 72 байт в UTF-8")
    public boolean isPasswordWithinBcryptLimit() {
        return password == null || password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }
}
