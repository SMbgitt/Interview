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

    @ModelAttribute("sectionKey")
    String sectionKey(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (path.equals("/") || path.startsWith("/catalog")) return "catalog";
        if (path.equals("/interview")) return "interview";
        if (path.startsWith("/assessment/attempts") || path.startsWith("/assessment/compare")
                || path.startsWith("/analytics") || path.startsWith("/recommendations")) return "results";
        if (path.startsWith("/account") || path.startsWith("/plans") || path.startsWith("/assessment")) {
            return "preparation";
        }
        return "";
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
