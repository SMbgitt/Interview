package ru.interview.trainer.admin;

import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import ru.interview.trainer.admin.AdminSection.Field;
import ru.interview.trainer.admin.AdminSection.Option;
import ru.interview.trainer.catalog.MaterialStorage;

import org.springframework.beans.DirectFieldAccessor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@PreAuthorize("hasRole('ADMIN')")
@Transactional(readOnly = true)
public class AdminService {

    private static final int PAGE_SIZE = 25;
    private static final Map<String, AdminSection> TARGETS = Map.of(
            "DIRECTION", AdminSection.DIRECTIONS,
            "CHAPTER", AdminSection.CHAPTERS,
            "TOPIC", AdminSection.TOPICS);

    private final AdminRepository records;
    private final QuestionBankRules bank;
    private final MaterialStorage storage;

    public AdminService(AdminRepository records, QuestionBankRules bank, MaterialStorage storage) {
        this.records = records;
        this.bank = bank;
        this.storage = storage;
    }

    public Page page(AdminSection section, int page) {
        if (page < 0 || page > Integer.MAX_VALUE / PAGE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Неверный номер страницы");
        }
        var entries = records.list(section, page * PAGE_SIZE, PAGE_SIZE + 1);
        boolean hasNext = entries.size() > PAGE_SIZE;
        return new Page(entries.stream().limit(PAGE_SIZE).map(entity -> row(section, entity)).toList(), hasNext);
    }

    private Row row(AdminSection section, Object entity) {
        var access = new DirectFieldAccessor(entity);
        long id = (Long) access.getPropertyValue("id");
        String label = value(access, section.labelProperty());
        if (section == AdminSection.REVIEWS) {
            String detail = value(access, "rate") + "/5 · " + value(access, "targetType")
                    + " #" + value(access, "targetId") + " · пользователь #" + value(access, "userId");
            return new Row(id, label, detail);
        }
        if (section == AdminSection.QUESTIONS || section == AdminSection.ANSWERS) {
            return new Row(id, label, Boolean.TRUE.equals(access.getPropertyValue("archived")) ? "В архиве" : "");
        }
        return new Row(id, label, "");
    }

    public Map<String, String> values(AdminSection section, long id) {
        ensureEditable(section);
        var access = new DirectFieldAccessor(require(section, id));
        Map<String, String> result = new LinkedHashMap<>();
        for (Field field : section.getFields()) {
            String current = switch (field.kind()) {
                case TARGET -> value(access, "targetType") + ":" + value(access, "targetId");
                case MATERIAL -> materialText(access);
                default -> value(access, field.name());
            };
            result.put(field.name(), current);
        }
        return result;
    }

    private String materialText(DirectFieldAccessor access) {
        try {
            return storage.read(value(access, "contentFile"));
        } catch (UncheckedIOException unavailable) {
            return "";
        }
    }

    public Map<String, List<Option>> choices(AdminSection section) {
        Map<String, List<Option>> result = new LinkedHashMap<>();
        for (Field field : section.getFields()) {
            switch (field.kind()) {
                case CHOICE -> result.put(field.name(), field.choices());
                case REFERENCE -> result.put(field.name(), options(field.reference(), ""));
                case TARGET -> result.put(field.name(), targetOptions());
                default -> { }
            }
        }
        return result;
    }

    private List<Option> targetOptions() {
        List<Option> targets = new ArrayList<>();
        targets.addAll(options(AdminSection.DIRECTIONS, "DIRECTION:"));
        targets.addAll(options(AdminSection.CHAPTERS, "CHAPTER:"));
        targets.addAll(options(AdminSection.TOPICS, "TOPIC:"));
        return targets;
    }

    private List<Option> options(AdminSection section, String prefix) {
        return records.all(section).stream().map(entity -> row(section, entity))
                .map(item -> new Option(prefix + item.id(),
                        (prefix.isEmpty() ? "" : section.getTitle() + " / ")
                                + "#" + item.id() + " · " + abbreviate(item.label())))
                .toList();
    }

    private static String abbreviate(String label) {
        return label.length() <= 90 ? label : label.substring(0, 87) + "…";
    }

    @Transactional
    public void save(AdminSection section, Long id, Map<String, String> input) {
        ensureEditable(section);
        bank.lockAuthoring();
        Object entity = id == null ? section.newEntity() : require(section, id);
        var access = new DirectFieldAccessor(entity);
        for (Field field : section.getFields()) {
            String raw = Optional.ofNullable(input.get(field.name())).orElse("").strip();
            switch (field.kind()) {
                case TARGET -> setTarget(access, raw);
                case MATERIAL -> setMaterial(access, raw);
                default -> {
                    Object previous = access.getPropertyValue(field.name());
                    Object next = parse(field, raw);
                    if (section == AdminSection.QUESTION_TYPES && id != null
                            && field.name().equals("questionType") && !Objects.equals(previous, next)) {
                        throw new AdminValidationException("Код существующего типа вопроса менять нельзя");
                    }
                    access.setPropertyValue(field.name(), next);
                }
            }
        }

        records.save(entity, id == null);
        bank.validate(section, (Long) access.getPropertyValue("id"));
    }

    @Transactional
    public void delete(AdminSection section, long id) {
        bank.lockAuthoring();
        records.delete(require(section, id));
    }

    private Object parse(Field field, String raw) {
        if (raw.isEmpty() && field.required()) {
            throw invalid(field.label());
        }
        return switch (field.kind()) {
            case TEXT, NOTE -> {
                if (raw.length() > field.max()) {
                    throw invalid(field.label());
                }
                yield raw.isEmpty() ? null : raw;
            }
            case FLAG -> raw.equals("true");
            case NUMBER -> parseInteger(field, raw);
            case CHOICE -> field.choices().stream().map(Option::value)
                    .filter(raw::equals).findFirst().orElseThrow(() -> invalid(field.label()));
            case REFERENCE -> reference(field.reference(), raw, field.label());
            default -> throw new IllegalArgumentException("Unrecognized field kind");
        };
    }

    private static int parseInteger(Field field, String raw) {
        try {
            int value = Integer.parseInt(raw);
            if (value >= field.min() && value <= field.max()) {
                return value;
            }
        } catch (NumberFormatException invalid) {
            // Report malformed and out-of-range values in the same form field.
        }
        throw invalid(field.label());
    }

    private Long reference(AdminSection section, String raw, String label) {
        try {
            long id = Long.parseLong(raw);
            if (id > 0 && records.find(section, id) != null) {
                return id;
            }
        } catch (NumberFormatException invalid) {
            // Field is reported below.
        }
        throw invalid(label);
    }

    private void setTarget(DirectFieldAccessor access, String raw) {
        String[] parts = raw.split(":", -1);
        if (parts.length != 2 || !TARGETS.containsKey(parts[0])) {
            throw invalid("Цель");
        }
        access.setPropertyValue("targetType", parts[0]);
        access.setPropertyValue("targetId", reference(TARGETS.get(parts[0]), parts[1], "Цель"));
    }

    private void setMaterial(DirectFieldAccessor access, String text) {
        if (text.isBlank() || text.length() > MaterialStorage.MAX_CHARACTERS) {
            throw invalid("Текст материала");
        }
        String previousKey = value(access, "contentFile");
        if (previousKey.isEmpty() || !text.equals(materialText(access).strip())) {
            access.setPropertyValue("contentFile", storage.write(text));
        }
    }

    private Object require(AdminSection section, long id) {
        Object entity = records.find(section, id);
        if (entity == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Запись не найдена");
        }
        return entity;
    }

    private static String value(DirectFieldAccessor access, String name) {
        return Objects.toString(access.getPropertyValue(name), "");
    }

    private static void ensureEditable(AdminSection section) {
        if (!section.isEditable()) {
            throw new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED, "Доступно только удаление отзывов");
        }
    }

    private static AdminValidationException invalid(String label) {
        return new AdminValidationException("Проверьте поле «" + label + "»");
    }

    public record Row(long id, String label, String detail) {
    }

    public record Page(List<Row> rows, boolean hasNext) {
    }
}
