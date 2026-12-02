package ru.interview.trainer.config;

import ru.interview.trainer.auth.AccountService;
import ru.interview.trainer.auth.RegistrationForm;

import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
public class AdministratorInitialization {

    @Bean
    ApplicationRunner bootstrapAdministrator(Environment environment, AccountService accounts) {
        return args -> {
            String username = environment.getProperty("APP_ADMIN_USERNAME");
            String email = environment.getProperty("APP_ADMIN_EMAIL");
            String password = environment.getProperty("APP_ADMIN_PASSWORD");
            if (username == null && email == null && password == null) {
                return;
            }
            if (username == null || email == null || password == null) {
                throw new IllegalStateException("Для создания администратора задайте все три переменные APP_ADMIN_*");
            }
            accounts.initializeAdministrator(new RegistrationForm(username, email, password));
        };
    }
}
