package ru.interview.trainer.catalog;

import java.io.UncheckedIOException;
import java.security.Principal;
import java.util.Map;
import java.util.stream.Collectors;

import ru.interview.trainer.review.ReviewService;
import ru.interview.trainer.review.ReviewService.CatalogTarget;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class CatalogController {

    private final CatalogService catalog;
    private final MaterialStorage storage;
    private final ReviewService reviews;

    public CatalogController(CatalogService catalog, MaterialStorage storage, ReviewService reviews) {
        this.catalog = catalog;
        this.storage = storage;
        this.reviews = reviews;
    }

    @GetMapping("/")
    public String home() {
        return "redirect:/catalog";
    }

    @GetMapping("/catalog")
    public String index(@RequestParam(required = false) Long level,
                        @RequestParam(defaultValue = "") String q, Model model) {
        String term = q.strip();
        if (term.length() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Поисковый запрос слишком длинный");
        }
        var qualifications = catalog.qualifications();
        model.addAttribute("catalogHome", true);
        model.addAttribute("qualifications", qualifications);
        model.addAttribute("qualificationNames", qualifications.stream()
                .collect(Collectors.toMap(Qualification::getId, Qualification::getName)));
        model.addAttribute("selectedLevel", level);
        model.addAttribute("searchTerm", term);
        model.addAttribute("directions", catalog.directions(level, term));
        return "catalog/index";
    }

    @GetMapping("/catalog/directions/{id}")
    public String direction(@PathVariable long id, Model model) {
        var direction = catalog.direction(id);
        model.addAttribute("assessmentDirection", id);
        model.addAttribute("heading", direction.getName());
        model.addAttribute("description", direction.getDescription());
        model.addAttribute("qualification", catalog.qualification(direction.getLevelId()).getName());
        model.addAttribute("parent", new Link("Каталог", "/catalog"));
        model.addAttribute("section", "Разделы программы");
        model.addAttribute("entries", catalog.chapters(id).stream()
                .map(item -> new Link(item.getName(), CatalogTarget.CHAPTER.path(item.getId())))
                .toList());
        return detail(model, CatalogTarget.DIRECTION, id);
    }

    @GetMapping("/catalog/chapters/{id}")
    public String chapter(@PathVariable long id, Model model) {
        var chapter = catalog.chapter(id);
        var direction = catalog.direction(chapter.getDirectionId());
        model.addAttribute("heading", chapter.getName());
        model.addAttribute("parent", new Link(direction.getName(), CatalogTarget.DIRECTION.path(direction.getId())));
        model.addAttribute("section", "Темы раздела");
        model.addAttribute("entries", catalog.topics(id).stream()
                .map(item -> new Link(item.getName(), CatalogTarget.TOPIC.path(item.getId())))
                .toList());
        return detail(model, CatalogTarget.CHAPTER, id);
    }

    @GetMapping("/catalog/topics/{id}")
    public String topic(@PathVariable long id, Model model) {
        var topic = catalog.topic(id);
        var chapter = catalog.chapter(topic.getChapterId());
        model.addAttribute("heading", topic.getName());
        model.addAttribute("description", topic.getDescription());
        model.addAttribute("parent", new Link(chapter.getName(), CatalogTarget.CHAPTER.path(chapter.getId())));
        model.addAttribute("section", "Учебные материалы");
        model.addAttribute("entries", catalog.materials(id).stream()
                .map(item -> new Link(item.getTitle(), "/catalog/materials/" + item.getId()))
                .toList());
        return detail(model, CatalogTarget.TOPIC, id);
    }

    @GetMapping("/catalog/materials/{id}")
    public String material(@PathVariable long id, Model model) {
        var material = catalog.material(id);
        var topic = catalog.topic(material.getTopicId());
        try {
            model.addAttribute("content", storage.read(material.getContentFile()));
        } catch (UncheckedIOException failure) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Учебный материал недоступен", failure);
        }
        model.addAttribute("material", material);
        model.addAttribute("parent", new Link(topic.getName(), CatalogTarget.TOPIC.path(topic.getId())));
        return "catalog/material";
    }

    @PostMapping("/catalog/reviews/{target}/{id}")
    public String review(@PathVariable CatalogTarget target, @PathVariable long id,
                         @RequestParam int rate, @RequestParam String comment,
                         Principal principal, RedirectAttributes redirect) {
        try {
            reviews.add(principal.getName(), target, id, comment, rate);
        } catch (DataIntegrityViolationException deleted) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Цель отзыва недоступна", deleted);
        }
        redirect.addFlashAttribute("notice", "Отзыв добавлен");
        return "redirect:" + target.path(id) + "#reviews";
    }

    private String detail(Model model, CatalogTarget target, long id) {
        model.addAllAttributes(Map.of("reviews", reviews.recent(target, id), "reviewType", target.name(),
                "reviewTargetId", id));
        return "catalog/detail";
    }

    public record Link(String name, String path) {
    }
}
