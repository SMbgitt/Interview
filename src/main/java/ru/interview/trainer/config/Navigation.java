package ru.interview.trainer.config;

import java.security.Principal;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice
public class Navigation {

    @ModelAttribute("notebookPage")
    boolean notebookPage(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !path.equals("/admin") && !path.startsWith("/admin/");
    }

    @ModelAttribute("viewer")
    String viewer(Principal principal) {
        return principal == null ? null : principal.getName();
    }

    @ModelAttribute("administrator")
    boolean administrator(HttpServletRequest request) {
        return request.isUserInRole("ADMIN");
    }
}
