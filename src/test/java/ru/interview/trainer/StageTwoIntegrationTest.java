package ru.interview.trainer;

import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "APP_ADMIN_USERNAME=stage2_admin",
        "APP_ADMIN_EMAIL=admin-fixture@example.test",
        "APP_ADMIN_PASSWORD=stage2-test-only!",
        "APP_MATERIALS_DIR=target/stage-two-test-materials"
})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class StageTwoIntegrationTest {

    private static final String PASSWORD = "candidate-test-only!";
    private static PostgreSQLContainer<?> postgres;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwords;

    @Autowired
    @Qualifier("demoCatalog")
    private ApplicationRunner demoCatalog;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        String externalUrl = System.getenv("TEST_JDBC_URL");
        if (externalUrl != null && !externalUrl.isBlank()) {
            String schema = "stage_two_it_" + unique();
            String separator = externalUrl.contains("?") ? "&" : "?";
            registry.add("spring.datasource.url", () -> externalUrl + separator + "currentSchema=" + schema);
            registry.add("spring.datasource.username", () -> System.getenv("TEST_DB_USER"));
            registry.add("spring.datasource.password", () -> System.getenv("TEST_DB_PASSWORD"));
            registry.add("spring.flyway.default-schema", () -> schema);
            return;
        }
        postgres = new PostgreSQLContainer<>("postgres:17");
        postgres.start();
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @AfterAll
    static void stopPostgres() {
        if (postgres != null) {
            postgres.stop();
        }
    }

    @Test
    void registersOnlyUserRoleEvenWithForgedRoleThenLogsInAndOut() throws Exception {
        String login = "candidate_" + unique();
        mvc.perform(post("/register").with(csrf())
                        .param("username", login).param("email", login + "@EXAMPLE.TEST")
                        .param("password", PASSWORD).param("role", "ADMIN"))
                .andExpect(redirectedUrl("/login?registered"));

        var account = jdbc.queryForMap("SELECT email, role, password_hash FROM users WHERE username = ?", login);
        assertThat(account.get("role")).isEqualTo("USER");
        assertThat(account.get("email")).isEqualTo(login + "@example.test");
        assertThat((String) account.get("password_hash")).startsWith("$2");
        assertThat(passwords.matches(PASSWORD, (String) account.get("password_hash"))).isTrue();

        var response = mvc.perform(formLogin().user(login).password(PASSWORD))
                .andExpect(authenticated().withRoles("USER"))
                .andExpect(redirectedUrl("/catalog")).andReturn();
        var session = (MockHttpSession) response.getRequest().getSession(false);
        mvc.perform(get("/admin").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/admin/levels").session(session).with(csrf())
                        .param("name", "Forged").param("rank", "3"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/logout").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/logout").session(session).with(csrf()))
                .andExpect(redirectedUrl("/login?logout")).andExpect(unauthenticated());
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void validatesRegistrationAndRequiresCsrf() throws Exception {
        String login = "duplicate_" + unique();
        mvc.perform(get("/register")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Создать аккаунт")));
        mvc.perform(post("/register").param("username", login).param("email", login + "@example.test")
                        .param("password", PASSWORD)).andExpect(status().isForbidden());
        mvc.perform(post("/register").with(csrf()).param("username", login).param("email", "wrong")
                        .param("password", "я".repeat(37)))
                .andExpect(status().isOk()).andExpect(content().string(containsString("72 байт")));
        register(login);
        mvc.perform(post("/register").with(csrf()).param("username", login)
                        .param("email", "duplicate@example.test").param("password", PASSWORD))
                .andExpect(status().isOk()).andExpect(content().string(containsString("уже используется")));
        mvc.perform(formLogin().user(login).password("wrong-password"))
                .andExpect(redirectedUrl("/login?error")).andExpect(unauthenticated());
    }

    @Test
    void authenticatesBootstrapAdminAndProtectsDirectRequests() throws Exception {
        mvc.perform(get("/admin")).andExpect(status().is3xxRedirection());
        var result = mvc.perform(formLogin().user("stage2_admin").password("stage2-test-only!"))
                .andExpect(authenticated().withRoles("ADMIN")).andReturn();
        var session = (MockHttpSession) result.getRequest().getSession(false);
        mvc.perform(get("/admin").session(session)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Банк тестов")));
        mvc.perform(post("/admin/levels").session(session).param("name", "Forged").param("rank", "2"))
                .andExpect(status().isForbidden());
    }

    @Test
    void opensCatalogHierarchyMaterialsAndLocalBootstrap() throws Exception {
        long direction = demoDirection();
        long level = id("SELECT level_id FROM directions WHERE id = ?", direction);
        long chapter = id("SELECT id FROM chapters WHERE direction_id = ? AND sort_order = 1", direction);
        long topic = id("SELECT id FROM topics WHERE chapter_id = ? AND sort_order = 1", chapter);
        long material = id("SELECT id FROM materials WHERE topic_id = ?", topic);
        mvc.perform(get("/catalog").param("level", String.valueOf(level))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Java Backend Junior")));
        mvc.perform(get("/catalog/directions/{id}", direction)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Основы Java")))
                .andExpect(content().string(not(containsString("Эталонный ответ"))));
        mvc.perform(get("/catalog/chapters/{id}", chapter)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Типы и объектная модель Java")));
        mvc.perform(get("/catalog/topics/{id}", topic)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Типы и равенство объектов")));
        mvc.perform(get("/catalog/materials/{id}", material)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Контракт equals и hashCode")));
        mvc.perform(get("/catalog/topics/{id}", Long.MAX_VALUE)).andExpect(status().isNotFound());
        mvc.perform(get("/webjars/bootstrap/5.3.8/css/bootstrap.min.css")).andExpect(status().isOk());
    }

    @Test
    void demoCoversEveryModeAndTopicAndKeepsDiagnosticClosed() {
        assertThat(jdbc.queryForList("""
                SELECT DISTINCT test_type FROM tests
                WHERE target_direction_id = ? OR target_topic_id IN (
                    SELECT topic.id FROM topics topic JOIN chapters chapter ON chapter.id = topic.chapter_id
                    WHERE chapter.direction_id = ?)
                """, String.class, demoDirection(), demoDirection()))
                .containsExactlyInAnyOrder("DIAGNOSTIC", "PRACTICE", "TOPIC_INTERVIEW", "MOCK", "FINAL");
        assertThat(id("""
                SELECT count(*) FROM questions q JOIN tests t ON t.id = q.test_id
                JOIN question_types qt ON qt.id = q.question_type_id
                WHERE t.target_direction_id = ? AND t.test_type = 'DIAGNOSTIC' AND qt.question_type <> 'OPEN'
                """, demoDirection())).isEqualTo(12);
        assertThat(id("""
                SELECT count(DISTINCT topic_id) FROM questions q JOIN tests t ON t.id = q.test_id
                WHERE t.target_direction_id = ? AND t.test_type = 'FINAL'
                    AND q.reference_answer IS NOT NULL AND q.evaluation_criteria IS NOT NULL
                """, demoDirection())).isEqualTo(4);
        assertThat(id("SELECT count(*) FROM directions WHERE name = 'Java Backend Junior'")).isEqualTo(1);
    }

    @Test
    void searchesCatalogByNameAndDescriptionWithQualification() throws Exception {
        long qualification = id("SELECT level_id FROM directions WHERE id = ?", demoDirection());
        mvc.perform(get("/catalog").param("q", "  BACKEND  "))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Java Backend Junior")));
        mvc.perform(get("/catalog").param("q", "PostgreSQL").param("level", String.valueOf(qualification)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Java Backend Junior")))
                .andExpect(content().string(containsString("Сбросить")));
        mvc.perform(get("/catalog").param("q", "%"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Программы не найдены")))
                .andExpect(content().string(not(containsString("Java Backend Junior"))));
        mvc.perform(get("/catalog").param("q", "a".repeat(101))).andExpect(status().isBadRequest());
    }

    @Test
    void runningDemoLoaderAgainKeepsTheSameCatalog() throws Exception {
        long direction = demoDirection();
        long questionCount = id("SELECT count(*) FROM questions");
        demoCatalog.run(new DefaultApplicationArguments(new String[0]));
        assertThat(demoDirection()).isEqualTo(direction);
        assertThat(id("SELECT count(*) FROM questions")).isEqualTo(questionCount);
    }

    @Test
    void managesCatalogAndProtectsReferencedParents() throws Exception {
        String prefix = "Data " + unique();
        create("levels", "name", prefix, "rank", "2");
        long level = id("SELECT id FROM levels WHERE name = ?", prefix);
        create("directions", "name", prefix, "levelId", level);
        long direction = id("SELECT id FROM directions WHERE name = ?", prefix);
        create("chapters", "name", prefix, "directionId", direction, "sortOrder", "1");
        long chapter = id("SELECT id FROM chapters WHERE name = ?", prefix);
        create("topics", "name", prefix, "chapterId", chapter, "sortOrder", "1", "levelAmount", "5");
        long topic = id("SELECT id FROM topics WHERE name = ?", prefix);
        create("materials", "title", prefix, "topicId", topic, "content", "<script>fixture</script>");
        long material = id("SELECT id FROM materials WHERE title = ?", prefix);

        mvc.perform(get("/admin/materials/{id}/edit", material).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(content().string(containsString("&lt;script&gt;fixture")));
        mvc.perform(get("/catalog/materials/{id}", material)).andExpect(status().isOk())
                .andExpect(content().string(containsString("&lt;script&gt;fixture&lt;/script&gt;")));
        adminPost("/admin/materials/" + material, "title", prefix, "topicId", topic, "content", "Обновлённый материал")
                .andExpect(redirectedUrl("/admin/materials"));
        mvc.perform(get("/catalog/materials/{id}", material)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Обновлённый материал")));

        adminPost("/admin/levels/" + level + "/delete")
                .andExpect(flash().attributeExists("error"));
        delete("materials", material);
        delete("topics", topic);
        delete("chapters", chapter);
        delete("directions", direction);
        delete("levels", level);
    }

    @Test
    void managesQuestionBankAndRejectsInconsistentChanges() throws Exception {
        String title = "Bank " + unique();
        long demo = demoDirection();
        long chapter = id("SELECT id FROM chapters WHERE direction_id = ? AND sort_order = 1", demo);
        long first = id("SELECT id FROM topics WHERE chapter_id = ? AND sort_order = 1", chapter);
        long second = id("SELECT id FROM topics WHERE chapter_id = ? AND sort_order = 2", chapter);
        long open = id("SELECT id FROM question_types WHERE question_type = 'OPEN'");
        long single = id("SELECT id FROM question_types WHERE question_type = 'SINGLE'");

        adminPost("/admin/question-types/" + single, "name", "Один ответ", "questionType", "SINGLE")
                .andExpect(redirectedUrl("/admin/question-types"));
        adminPost("/admin/question-types/" + single, "name", "Неверная смена", "questionType", "OPEN")
                .andExpect(content().string(containsString("Код существующего типа")));
        adminPost("/admin/question-types/" + single, "name", "Один вариант", "questionType", "SINGLE")
                .andExpect(redirectedUrl("/admin/question-types"));

        create("tests", "title", title, "target", "TOPIC:" + first, "testType", "TOPIC_INTERVIEW");
        long test = id("SELECT id FROM tests WHERE title = ?", title);
        adminPost("/admin/questions", "text", title, "testId", test, "topicId", second,
                        "questionTypeId", single, "difficulty", "2")
                .andExpect(content().string(containsString("Тема вопроса должна входить")));
        adminPost("/admin/questions", "text", title, "testId", test, "topicId", first,
                        "questionTypeId", open, "difficulty", "2")
                .andExpect(content().string(containsString("Открытому вопросу нужны эталон и критерии")));
        create("questions", "text", title, "testId", test, "topicId", first,
                "questionTypeId", single, "difficulty", "2");
        long question = id("SELECT id FROM questions WHERE text = ?", title);
        create("answers", "text", title, "questionId", question, "correct", "true");
        long answer = id("SELECT id FROM question_answers WHERE text = ?", title);
        adminPost("/admin/answers", "text", title + " second", "questionId", question, "correct", "true")
                .andExpect(content().string(containsString("только один активный правильный вариант")));
        adminPost("/admin/tests/" + test, "title", title, "target", "TOPIC:" + second, "testType", "TOPIC_INTERVIEW")
                .andExpect(content().string(containsString("Тема вопроса должна входить")));
        assertThat(id("SELECT target_id FROM tests WHERE id = ?", test)).isEqualTo(first);

        adminPost("/admin/answers/" + answer, "text", title, "questionId", question, "correct", "true", "archived", "true")
                .andExpect(redirectedUrl("/admin/answers"));
        assertThat(jdbc.queryForObject("SELECT archived FROM question_answers WHERE id = ?", Boolean.class, answer))
                .isTrue();
        delete("answers", answer);
        delete("questions", question);
        delete("tests", test);
    }

    @Test
    void reviewAuthorComesFromSessionAndAdminCanModerate() throws Exception {
        String login = "reviewer_" + unique();
        String comment = "Проверка отзывов " + unique();
        register(login);
        long demo = demoDirection();
        mvc.perform(post("/catalog/reviews/DIRECTION/{id}", demo).with(user(login)).with(csrf())
                        .param("rate", "5").param("comment", comment).param("userId", "0"))
                .andExpect(redirectedUrl("/catalog/directions/" + demo + "#reviews"));
        long owner = id("SELECT id FROM users WHERE username = ?", login);
        assertThat(id("SELECT user_id FROM user_review WHERE comment = ?", comment)).isEqualTo(owner);
        mvc.perform(post("/catalog/reviews/DIRECTION/{id}", demo).with(user(login)).with(csrf())
                        .param("rate", "6").param("comment", comment))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/admin/reviews").with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(content().string(containsString(comment)));
        delete("reviews", id("SELECT id FROM user_review WHERE comment = ?", comment));
    }

    private void register(String login) throws Exception {
        mvc.perform(post("/register").with(csrf()).param("username", login)
                        .param("email", login + "@example.test").param("password", PASSWORD))
                .andExpect(redirectedUrl("/login?registered"));
    }

    private void create(String section, Object... fields) throws Exception {
        adminPost("/admin/" + section, fields).andExpect(redirectedUrl("/admin/" + section));
    }

    private void delete(String section, long id) throws Exception {
        adminPost("/admin/" + section + "/" + id + "/delete").andExpect(flash().attributeExists("notice"));
    }

    private ResultActions adminPost(String route, Object... fields) throws Exception {
        MockHttpServletRequestBuilder request = post(route).with(user("admin").roles("ADMIN")).with(csrf());
        for (int index = 0; index < fields.length; index += 2) {
            request.param((String) fields[index], fields[index + 1].toString());
        }
        return mvc.perform(request);
    }

    private long demoDirection() {
        return id("SELECT id FROM directions WHERE name = 'Java Backend Junior'");
    }

    private long id(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private static String unique() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }
}
