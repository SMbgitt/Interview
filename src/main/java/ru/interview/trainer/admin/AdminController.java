package ru.interview.trainer.admin;

import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.Map;

import ru.interview.trainer.admin.AdminSection.Field;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin")
public class AdminController {

    private final AdminService admin;

    public AdminController(AdminService admin) {
        this.admin = admin;
    }

    @ModelAttribute("sections")
    AdminSection[] sections() {
        return AdminSection.values();
    }

    @GetMapping
    public String home() {
        return "admin/index";
    }

    @GetMapping("/{resource}")
    public String list(@PathVariable String resource, @RequestParam(defaultValue = "0") int page, Model model) {
        AdminSection section = section(resource);
        model.addAttribute("section", section);
        model.addAttribute("pageNumber", page);
        model.addAttribute("page", admin.page(section, page));
        return "admin/list";
    }

    @GetMapping("/{resource}/new")
    public String create(@PathVariable String resource, Model model) {
        return form(model, section(resource), null, Map.of());
    }

    @GetMapping("/{resource}/{id}/edit")
    public String edit(@PathVariable String resource, @PathVariable long id, Model model) {
        AdminSection section = section(resource);
        return form(model, section, id, admin.values(section, id));
    }

    @PostMapping({"/{resource}", "/{resource}/{id}"})
    public String save(@PathVariable String resource, @PathVariable(required = false) Long id,
                       @RequestParam Map<String, String> input, Model model, RedirectAttributes redirect) {
        AdminSection section = section(resource);
        try {
            admin.save(section, id, input);
        } catch (AdminValidationException invalid) {
            model.addAttribute("error", invalid.getMessage());
            return form(model, section, id, input);
        } catch (DataIntegrityViolationException conflict) {
            model.addAttribute("error", "Проверьте уникальность полей, допустимость режима теста и связанные записи");
            return form(model, section, id, input);
        } catch (UncheckedIOException unavailable) {
            model.addAttribute("error", "Хранилище материалов недоступно");
            return form(model, section, id, input);
        }
        redirect.addFlashAttribute("notice", "Запись сохранена");
        return "redirect:/admin/" + section.getPath();
    }

    @PostMapping("/{resource}/{id}/delete")
    public String delete(@PathVariable String resource, @PathVariable long id, RedirectAttributes redirect) {
        AdminSection section = section(resource);
        try {
            admin.delete(section, id);
            redirect.addFlashAttribute("notice", "Запись удалена");
        } catch (DataIntegrityViolationException conflict) {
            redirect.addFlashAttribute("error", "Удаление невозможно: запись используется в других данных");
        }
        return "redirect:/admin/" + section.getPath();
    }

    private String form(Model model, AdminSection section, Long id, Map<String, String> input) {
        if (!section.isEditable()) {
            throw new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED);
        }
        model.addAttribute("section", section);
        model.addAttribute("id", id);
        model.addAttribute("choices", admin.choices(section));
        // Echo only known fields and keep the form bounded even for malformed requests.
        var values = section.getFields().stream().map(Field::name).filter(input::containsKey)
                .collect(java.util.stream.Collectors.toMap(name -> name, name -> input.get(name)
                        .substring(0, Math.min(20_000, input.get(name).length()))));
        model.addAttribute("values", values);
        return "admin/form";
    }

    private static AdminSection section(String resource) {
        return Arrays.stream(AdminSection.values()).filter(value -> value.getPath().equals(resource))
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
