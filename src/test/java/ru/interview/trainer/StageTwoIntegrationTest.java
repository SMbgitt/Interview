package ru.interview.trainer;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import ru.interview.trainer.ai.AiFailure;
import ru.interview.trainer.ai.InterviewProvider;
import ru.interview.trainer.assessment.AiDialogueService;
import ru.interview.trainer.assessment.AttemptService;
import ru.interview.trainer.assessment.OpenAnswerEvaluator;
import ru.interview.trainer.learning.PlanService;
import ru.interview.trainer.learning.PlanData.Status;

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
        "APP_MATERIALS_DIR=target/stage-two-test-materials",
        "interview.limits.attempts-per-user=20",
        "interview.limits.attempts-per-app=300",
        "interview.limits.calls-per-user=100",
        "interview.limits.calls-per-app=1000"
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
    private AttemptService attempts;

    @Autowired
    private PlanService plans;

    @Autowired
    private AiDialogueService dialogue;

    @MockitoSpyBean
    private OpenAnswerEvaluator evaluator;

    @MockitoSpyBean
    private InterviewProvider interviewer;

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
                .andExpect(redirectedUrl("/account")).andReturn();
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
        for (String page : List.of("/catalog/directions/" + direction, "/catalog/chapters/" + chapter,
                "/catalog/topics/" + topic, "/catalog/materials/" + material, "/plans", "/assessment/attempts", "/account")) {
            mvc.perform(get(page)).andExpect(status().is3xxRedirection())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern("**/login"));
        }
        String reader = "catalog_" + unique();
        register(reader);
        mvc.perform(get("/catalog/directions/{id}", direction).with(user(reader))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Основы Java")))
                .andExpect(content().string(not(containsString("Эталонный ответ"))));
        mvc.perform(get("/catalog/chapters/{id}", chapter).with(user(reader))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Типы и объектная модель Java")));
        mvc.perform(get("/catalog/topics/{id}", topic).with(user(reader))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Типы и равенство объектов")));
        mvc.perform(get("/catalog/materials/{id}", material).with(user(reader))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Контракт equals и hashCode")));
        mvc.perform(get("/catalog/topics/{id}", Long.MAX_VALUE).with(user(reader))).andExpect(status().isNotFound());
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
    void tracksReadingForEachAccountWithoutAwardingStudyProgress() throws Exception {
        String candidate = "reader_" + unique();
        String other = "other_reader_" + unique();
        register(candidate);
        register(other);
        long owner = id("SELECT id FROM users WHERE username=?", candidate);
        long direction = planDirection();
        long chapter = id("INSERT INTO chapters(direction_id,name,sort_order) VALUES (?,'Чтение',1) RETURNING id", direction);
        long topic = id("""
                INSERT INTO topics(chapter_id,name,level_amount,sort_order)
                VALUES (?,'Тема с двумя материалами',10,1) RETURNING id
                """, chapter);
        long first = id("INSERT INTO materials(topic_id,title,content_file) VALUES (?,'Материал 1','demo/java-core.txt') RETURNING id", topic);
        long second = id("INSERT INTO materials(topic_id,title,content_file) VALUES (?,'Материал 2','demo/java-core.txt') RETURNING id", topic);
        long plan = plans.start(owner, direction);
        String chapterPage = "/catalog/chapters/" + chapter;
        String topicPage = "/catalog/topics/" + topic;
        String firstPage = "/catalog/materials/" + first;
        String secondPage = "/catalog/materials/" + second;

        mvc.perform(get(chapterPage).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("data-reading-state=\"unopened\"")));
        mvc.perform(get(topicPage).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("data-reading-visit")));
        mvc.perform(post(topicPage + "/visit").with(user(candidate))).andExpect(status().isForbidden());
        mvc.perform(post(topicPage + "/visit").with(user(candidate)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(chapterPage).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("data-reading-state=\"opened\"")));
        mvc.perform(post(firstPage + "/visit").with(user(candidate)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(post(firstPage + "/reading").with(user(candidate)).with(csrf()).param("read", "true"))
                .andExpect(redirectedUrl(topicPage));
        mvc.perform(post(firstPage + "/visit").with(user(candidate)).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(topicPage).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("data-reading-state=\"read\"")))
                .andExpect(content().string(containsString("data-reading-state=\"unopened\"")));
        mvc.perform(get(chapterPage).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("data-reading-state=\"opened\"")));
        mvc.perform(post(secondPage + "/reading").with(user(candidate)).with(csrf()).param("read", "true"))
                .andExpect(redirectedUrl(topicPage));
        mvc.perform(get("/plans/{id}", plan).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("data-reading-state=\"read\"")));
        assertThat(plans.find(owner, plan).progress().mastered()).isZero();
        mvc.perform(get(chapterPage).with(user(other))).andExpect(status().isOk())
                .andExpect(content().string(containsString("data-reading-state=\"unopened\"")));
        mvc.perform(post(firstPage + "/reading").with(user(candidate)).with(csrf()).param("read", "false"))
                .andExpect(redirectedUrl(firstPage));
        mvc.perform(get(chapterPage).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("data-reading-state=\"opened\"")));
    }

    @Test
    void extraDemoTracksPopulateTheCatalogAndSupportAnOfflinePlan() throws Exception {
        var programNames = List.of("Frontend Junior", "QA Engineer Junior", "Data Analyst Middle");
        var catalog = mvc.perform(get("/catalog")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        for (String name : programNames) {
            assertThat(catalog).contains(name);
            long direction = id("SELECT id FROM directions WHERE name=?", name);
            assertThat(id("""
                    SELECT count(*) FROM materials m JOIN topics p ON p.id=m.topic_id JOIN chapters c ON c.id=p.chapter_id
                    WHERE c.direction_id=?
                    """, direction)).isEqualTo(4);
            assertThat(id("""
                    SELECT count(*) FROM questions q JOIN topics p ON p.id=q.topic_id JOIN chapters c ON c.id=p.chapter_id
                    WHERE c.direction_id=?
                    """, direction)).isEqualTo(32);
        }
        long middle = id("SELECT id FROM levels WHERE name='Middle'");
        mvc.perform(get("/catalog").param("level", String.valueOf(middle))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Data Analyst Middle")))
                .andExpect(content().string(not(containsString("Frontend Junior"))));

        String candidate = "demo_tracks_" + unique();
        register(candidate);
        long owner = id("SELECT id FROM users WHERE username=?", candidate);
        long direction = id("SELECT id FROM directions WHERE name='Frontend Junior'");
        long plan = plans.start(owner, direction);
        long diagnosis = id("SELECT id FROM tests WHERE target_direction_id=? AND test_type='DIAGNOSTIC'", direction);
        finishPlanTest(owner, plan, diagnosis, false);
        assertThat(plans.find(owner, plan).progress().current()).isZero();
        for (var row : plans.find(owner, plan).progress().topics()) {
            long check = id("SELECT id FROM tests WHERE target_topic_id=? AND test_type='TOPIC_INTERVIEW'", row.topic().id());
            finishPlanTest(owner, plan, check, true);
        }
        long finalTest = id("SELECT id FROM tests WHERE target_direction_id=? AND test_type='FINAL'", direction);
        finishPlanTest(owner, plan, finalTest, true);
        assertThat(plans.find(owner, plan).plan().status()).isEqualTo("COMPLETED");
        assertThat(plans.find(owner, plan).progress().current()).isEqualTo(40);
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
        String reader = "material_" + unique();
        register(reader);
        mvc.perform(get("/catalog/materials/{id}", material).with(user(reader))).andExpect(status().isOk())
                .andExpect(content().string(containsString("&lt;script&gt;fixture&lt;/script&gt;")));
        adminPost("/admin/materials/" + material, "title", prefix, "topicId", topic, "content", "Обновлённый материал")
                .andExpect(redirectedUrl("/admin/materials"));
        mvc.perform(get("/catalog/materials/{id}", material).with(user(reader))).andExpect(status().isOk())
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

    @Test
    void persistsAttemptsAcrossSessionsAndMakesCompletionIdempotent() throws Exception {
        String candidate = "attempt_" + unique();
        String other = "other_" + unique();
        register(candidate);
        register(other);
        long owner = id("SELECT id FROM users WHERE username=?", candidate);
        long topic = id("""
                SELECT p.id FROM topics p JOIN chapters c ON c.id=p.chapter_id
                WHERE c.direction_id=? ORDER BY p.id LIMIT 1
                """, demoDirection());
        long test = id("""
                INSERT INTO tests(target_type,target_id,title,test_type)
                VALUES ('TOPIC',?,'Проверка истории','PRACTICE') RETURNING id
                """, topic);
        long question = id("""
                INSERT INTO questions(text,test_id,topic_id,difficulty,question_type_id,reference_answer)
                VALUES ('Исходный вопрос',?,?,1,(SELECT id FROM question_types WHERE question_type='SINGLE'),'Скрытый эталон')
                RETURNING id
                """, test, topic);
        long correct = id("INSERT INTO question_answers(question_id,text,is_correct) VALUES (?,'Исходный вариант',true) RETURNING id", question);
        long wrong = id("INSERT INTO question_answers(question_id,text,is_correct) VALUES (?,'Другой вариант',false) RETURNING id", question);
        UUID key = UUID.randomUUID();
        var start = mvc.perform(post("/assessment/tests/{id}", test).with(user(candidate)).with(csrf())
                        .param("key", key.toString())).andExpect(status().is3xxRedirection()).andReturn();
        long attempt = attempts.start(owner, test, key);
        String url = "/assessment/attempts/" + attempt;
        assertThat(start.getResponse().getRedirectedUrl()).isEqualTo(url);
        mvc.perform(get(url).with(user(other))).andExpect(status().isNotFound());
        mvc.perform(get(url + "/result").with(user(other))).andExpect(status().isNotFound());
        mvc.perform(get(url + "/result").with(user(candidate))).andExpect(status().isConflict());
        var realLogin = mvc.perform(formLogin().user(candidate).password(PASSWORD)).andExpect(authenticated()).andReturn();
        var originalSession = (MockHttpSession) realLogin.getRequest().getSession(false);
        mvc.perform(get(url).session(originalSession)).andExpect(content().string(containsString("Вопрос 1 из 1")))
                .andExpect(content().string(not(containsString("Скрытый эталон"))));
        mvc.perform(post("/logout").session(originalSession).with(csrf())).andExpect(status().is3xxRedirection());
        mvc.perform(get(url)).andExpect(status().is3xxRedirection());
        var resumedLogin = mvc.perform(formLogin().user(candidate).password(PASSWORD)).andReturn();
        var resumedSession = (MockHttpSession) resumedLogin.getRequest().getSession(false);
        mvc.perform(get("/assessment/attempts").session(resumedSession)).andExpect(content().string(containsString("Продолжить")));
        long item = attempts.view(owner, attempt).question().id();
        mvc.perform(post(url + "/answer").session(resumedSession).param("question", "" + item)
                .param("choices", "" + correct)).andExpect(status().isForbidden());
        mvc.perform(post(url + "/answer").session(resumedSession).with(csrf()).param("question", "" + item))
                .andExpect(flash().attribute("assessmentError", "Выберите допустимые варианты ответа"));
        mvc.perform(post(url + "/answer").session(resumedSession).with(csrf()).param("question", "" + item)
                .param("choices", "" + correct)).andExpect(redirectedUrl(url));
        attempts.answer(owner, attempt, item, List.of(wrong), null);
        assertThat(jdbc.queryForList("SELECT question_answer_id FROM selected_answers WHERE session_answer_id=?",
                Long.class, item)).containsExactly(correct);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var startTogether = new CountDownLatch(1);
            var first = pool.submit(() -> { startTogether.await(); return attempts.finish(owner, attempt); });
            var second = pool.submit(() -> { startTogether.await(); return attempts.finish(owner, attempt); });
            startTogether.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS)).isTrue();
            assertThat(second.get(10, TimeUnit.SECONDS)).isTrue();
        }
        jdbc.update("UPDATE questions SET text='Новая формулировка',difficulty=3 WHERE id=?", question);
        jdbc.update("UPDATE question_answers SET text='Новый вариант',is_correct=false WHERE id=?", correct);
        jdbc.update("UPDATE question_answers SET is_correct=true WHERE id=?", wrong);
        mvc.perform(get(url + "/result").session(resumedSession)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Исходный вопрос")))
                .andExpect(content().string(containsString("Исходный вариант")))
                .andExpect(content().string(not(containsString("Новая формулировка"))));
        assertThat(attempts.result(owner, attempt).attempt().score()).isEqualByComparingTo("100.00");
        long repeat = attempts.start(owner, test, UUID.randomUUID());
        assertThat(repeat).isNotEqualTo(attempt);
        assertThat(attempts.view(owner, repeat).question().text()).isEqualTo("Новая формулировка");
        assertThat(attempts.history(owner)).hasSize(2);
    }

    @Test
    void keepsOpenAnswersPendingWithoutInventingAnEvaluation() throws Exception {
        String candidate = "open_" + unique();
        register(candidate);
        long owner = id("SELECT id FROM users WHERE username=?", candidate);
        long direction = demoDirection();
        long topic = id("""
                SELECT p.id FROM topics p JOIN chapters c ON c.id=p.chapter_id
                WHERE c.direction_id=? ORDER BY p.id LIMIT 1
                """, direction);
        long test = id("""
                INSERT INTO tests(target_type,target_id,title,test_type)
                VALUES ('DIRECTION',?,'Открытая тренировка','PRACTICE') RETURNING id
                """, direction);
        jdbc.update("""
                INSERT INTO questions(text,test_id,topic_id,difficulty,question_type_id,reference_answer,evaluation_criteria)
                VALUES ('Расскажите о транзакции',?,?,2,(SELECT id FROM question_types WHERE question_type='OPEN'),'Эталон','Критерии')
                """, test, topic);
        long attempt = attempts.start(owner, test, UUID.randomUUID());
        long item = attempts.view(owner, attempt).question().id();
        attempts.answer(owner, attempt, item, List.of(), "Транзакция сохраняет согласованность.");
        assertThat(attempts.finish(owner, attempt)).isFalse();
        assertThat(attempts.view(owner, attempt).awaitingEvaluation()).isTrue();
        assertThat(jdbc.queryForObject("SELECT score FROM session_answers WHERE id=?", java.math.BigDecimal.class, item)).isNull();
        assertThat(jdbc.queryForObject("SELECT user_text FROM session_answers WHERE id=?", String.class, item))
                .isEqualTo("Транзакция сохраняет согласованность.");
        org.mockito.Mockito.doThrow(new AiFailure("NETWORK_OR_TIMEOUT", false)).doCallRealMethod()
                .when(evaluator).evaluate(org.mockito.ArgumentMatchers.any());
        UUID failedCall = UUID.randomUUID();
        dialogue.process(owner, attempt, item, failedCall);
        assertThat(dialogue.pending(owner, attempt).error()).isEqualTo("NETWORK_OR_TIMEOUT");
        assertThat(jdbc.queryForObject("SELECT score FROM session_answers WHERE id=?", java.math.BigDecimal.class, item)).isNull();
        dialogue.process(owner, attempt, item, failedCall);
        assertThat(id("SELECT count(*) FROM interview_ai_calls WHERE user_test_id=?", attempt)).isEqualTo(1);
        UUID retry = UUID.randomUUID();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var together = new CountDownLatch(1);
            var requests = java.util.stream.IntStream.range(0, 2).mapToObj(index -> workers.submit(() -> {
                together.await();
                dialogue.process(owner, attempt, item, retry);
                return true;
            })).toList();
            together.countDown();
            for (var call : requests) assertThat(call.get(10, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(attempts.result(owner, attempt).attempt().score()).isEqualByComparingTo("84.60");
        assertThat(id("SELECT count(*) FROM interview_ai_calls WHERE user_test_id=?", attempt)).isEqualTo(2);
        assertThat(id("SELECT count(*) FROM answer_recommendation WHERE session_answer_id=?", item)).isEqualTo(1);
        var old = attempts.result(owner, attempt).feedback().getFirst().ai();
        assertThat(old.model()).isEqualTo("local-mock");
        assertThat(old.promptVersion()).isEqualTo("evaluator-v1");
        mvc.perform(get("/assessment/attempts/{id}/result", attempt).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("демонстрационные оценки MOCK")));

        long capped = attempts.start(owner, test, UUID.randomUUID());
        long cappedItem = attempts.view(owner, capped).question().id();
        attempts.answer(owner, capped, cappedItem, List.of(), "Ответ при исчерпанном лимите");
        jdbc.update("""
                INSERT INTO interview_ai_calls(id,user_test_id,session_answer_id,operation,mode,model,prompt_version,status,expires_at)
                SELECT gen_random_uuid(),?,?,'EVALUATE','MOCK','test-fixture','test-v1','ERROR',now()
                FROM generate_series(1,40)
                """, capped, cappedItem);
        dialogue.process(owner, capped, cappedItem, UUID.randomUUID());
        assertThat(dialogue.pending(owner, capped).error()).isEqualTo("BUDGET");
        assertThat(dialogue.pending(owner, capped).canProcess()).isFalse();
        assertThat(id("SELECT count(*) FROM interview_ai_calls WHERE user_test_id=?", capped)).isEqualTo(40);

        jdbc.update("""
                UPDATE interview_ai_calls SET error_code='EXPIRED' WHERE id=(
                    SELECT id FROM interview_ai_calls WHERE user_test_id=? ORDER BY id LIMIT 1
                )
                """, capped);
        assertThat(dialogue.pending(owner, capped).canProcess()).isTrue();
        var recovery = dialogue.pending(owner, capped).nonce().toString();
        mvc.perform(post("/assessment/attempts/{id}/ai", capped).with(user(candidate))
                        .param("item", "" + cappedItem).param("nonce", recovery)).andExpect(status().isForbidden());
        mvc.perform(post("/assessment/attempts/{id}/ai", capped).with(user(candidate)).with(csrf())
                        .param("item", "" + cappedItem).param("nonce", recovery)).andExpect(status().is3xxRedirection());
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(5)).until(
                () -> "COMPLETED".equals(attempts.view(owner, capped).attempt().status()));
        assertThat(attempts.result(owner, capped).attempt().score()).isEqualByComparingTo("84.60");
        assertThat(attempts.result(owner, capped).feedback().getFirst().reference()).isNull();
        assertThat(id("SELECT count(*) FROM interview_ai_calls WHERE user_test_id=?", capped)).isEqualTo(41);
    }

    @Test
    void preventsConcurrentStartsFromCrossingAccountLimit() throws Exception {
        String candidate = "quota_" + unique();
        register(candidate);
        long owner = id("SELECT id FROM users WHERE username=?", candidate);
        long direction = planDirection();
        long chapter = id("INSERT INTO chapters(direction_id,name,sort_order) VALUES (?,'Quota',1) RETURNING id", direction);
        long topic = id("INSERT INTO topics(chapter_id,name,level_amount,sort_order) VALUES (?,'Quota',10,1) RETURNING id", chapter);
        long test = planTest(direction, "DIRECTION", "PRACTICE");
        closedQuestion(test, topic, 1);
        for (int i = 0; i < 19; i++) attempts.start(owner, test, UUID.randomUUID());
        try (var workers = Executors.newFixedThreadPool(2)) {
            var together = new CountDownLatch(1);
            var requests = java.util.stream.IntStream.range(0, 2).mapToObj(index -> workers.submit(() -> {
                together.await();
                try {
                    attempts.start(owner, test, UUID.randomUUID());
                    return 200;
                } catch (org.springframework.web.server.ResponseStatusException rejected) {
                    return rejected.getStatusCode().value();
                }
            })).toList();
            together.countDown();
            assertThat(List.of(requests.getFirst().get(10, TimeUnit.SECONDS),
                    requests.getLast().get(10, TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 429);
        }
        assertThat(id("SELECT count(*) FROM user_tests WHERE user_id=?", owner)).isEqualTo(20);
        mvc.perform(post("/assessment/tests/{id}", test).with(user(candidate)).with(csrf())
                        .param("key", UUID.randomUUID().toString()))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().string(containsString("Лимит новых попыток. Попробуйте позже")))
                .andExpect(content().string(containsString("Начать новую попытку")));
    }

    @Test
    void persistsClarificationsButMockAndMixedResultsCannotAdvanceAPlan() throws Exception {
        String candidate = "ai_plan_" + unique();
        String stranger = "ai_other_" + unique();
        register(candidate);
        register(stranger);
        long owner = id("SELECT id FROM users WHERE username=?", candidate);
        long direction = demoDirection();
        var topics = jdbc.queryForList("""
                SELECT p.id FROM topics p JOIN chapters c ON c.id=p.chapter_id
                WHERE c.direction_id=? ORDER BY c.sort_order,p.sort_order
                """, Long.class, direction);
        long plan = plans.start(owner, direction);
        long diagnostic = id("SELECT id FROM tests WHERE target_direction_id=? AND test_type='DIAGNOSTIC'", direction);
        long intake = attempts.start(owner, diagnostic, UUID.randomUUID(), plan);
        for (var question = attempts.view(owner, intake).question(); question != null;
                question = attempts.view(owner, intake).question()) {
            long item = question.id();
            boolean correct = id("SELECT (question_snapshot->>'topicId')::bigint FROM session_answers WHERE id=?", item)
                    != topics.getFirst();
            var options = jdbc.queryForList("""
                    SELECT (value->>'id')::bigint FROM session_answers,jsonb_array_elements(question_snapshot->'options')
                    WHERE session_answers.id=? AND (value->>'correct')::boolean=?
                    LIMIT ?
                    """, Long.class, item, correct, correct ? 10 : 1);
            attempts.answer(owner, intake, item, options, null);
        }
        assertThat(attempts.finish(owner, intake)).isTrue();
        assertThat(plans.find(owner, plan).progress().current()).isEqualTo(30);
        long thematic = id("SELECT id FROM tests WHERE target_topic_id=? AND test_type='TOPIC_INTERVIEW'", topics.getFirst());
        long attempt = attempts.start(owner, thematic, UUID.randomUUID(), plan);
        long item = attempts.view(owner, attempt).question().id();
        String mainQuestion = attempts.view(owner, attempt).question().text();
        org.mockito.Mockito.doReturn(new ru.interview.trainer.ai.AiReply<>("Первое уточнение?", "local-mock", "interviewer-v1", null))
                .doReturn(new ru.interview.trainer.ai.AiReply<>("Второе уточнение?", "local-mock", "interviewer-v1", null))
                .doReturn(new ru.interview.trainer.ai.AiReply<>("Третье уточнение?", "local-mock", "interviewer-v1", null))
                .when(interviewer).clarify(org.mockito.ArgumentMatchers.argThat(input -> input.question().equals(mainQuestion)));
        attempts.answer(owner, attempt, item, List.of(), "Экранируемый текст <script>candidate</script>");
        mvc.perform(get("/assessment/attempts/{id}", attempt).with(user(stranger))).andExpect(status().isNotFound());
        mvc.perform(post("/assessment/attempts/{id}/ai", attempt).with(user(stranger)).with(csrf())
                        .param("item", "" + item).param("nonce", UUID.randomUUID().toString())).andExpect(status().isNotFound());
        UUID nonce = UUID.randomUUID();
        dialogue.process(owner, attempt, item, nonce);
        dialogue.process(owner, attempt, item, nonce);
        var question = dialogue.pending(owner, attempt).unanswered();
        assertThat(question).isNotNull();
        mvc.perform(get("/assessment/attempts/{id}", attempt).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("&lt;script&gt;candidate&lt;/script&gt;")))
                .andExpect(content().string(containsString("Ваш ответ на уточнение")))
                .andExpect(content().string(containsString("data-speech-question=\"true\"")))
                .andExpect(content().string(containsString("/js/interview-voice.js")));
        dialogue.answerClarification(owner, attempt, item, question.id(), "Пояснение кандидата");
        dialogue.process(owner, attempt, item, UUID.randomUUID());
        var second = dialogue.pending(owner, attempt).unanswered();
        assertThat(second.question()).isEqualTo("Второе уточнение?");
        dialogue.answerClarification(owner, attempt, item, second.id(), "Второе пояснение");
        jdbc.update("UPDATE user_tests SET ai_mode='OPENROUTER' WHERE id=?", attempt);
        dialogue.process(owner, attempt, item, UUID.randomUUID());
        assertThat(dialogue.pending(owner, attempt).error()).isEqualTo("MODE_MISMATCH");
        assertThat(id("SELECT count(*) FROM interview_ai_calls WHERE user_test_id=?", attempt)).isEqualTo(2);
        jdbc.update("UPDATE user_tests SET ai_mode='MOCK' WHERE id=?", attempt);
        dialogue.process(owner, attempt, item, UUID.randomUUID());
        completeOpen(owner, attempt);
        assertThat(attempts.result(owner, attempt).feedback().getFirst().clarifications()).hasSize(2);
        assertThat(plans.find(owner, plan).progress().current()).isEqualTo(30);
        assertThat(attempts.finish(owner, attempt)).isTrue();
        jdbc.update("UPDATE user_tests SET ai_mode='MIXED' WHERE id=?", attempt);
        assertThat(plans.find(owner, plan).progress().current()).isEqualTo(30);
        long closedThematic = planTest(topics.getFirst(), "TOPIC", "TOPIC_INTERVIEW");
        closedQuestion(closedThematic, topics.getFirst(), 1);
        closedQuestion(closedThematic, topics.getFirst(), 2);
        finishPlanTest(owner, plan, closedThematic, true);
        assertThat(plans.find(owner, plan).progress().current()).isEqualTo(40);

        long finalTest = id("SELECT id FROM tests WHERE target_direction_id=? AND test_type='FINAL'", direction);
        var low = new OpenAnswerEvaluator.Evaluation(java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO,
                "Контролируемая оценка теста", List.of(), List.of(), List.of(), List.of());
        org.mockito.Mockito.doReturn(new ru.interview.trainer.ai.AiReply<>(low, "test-fixture", "test-v1", null))
                .when(evaluator).evaluate(org.mockito.ArgumentMatchers.argThat(input -> input.answer().equals("Неудачная попытка")));
        long failed = attempts.start(owner, finalTest, UUID.randomUUID(), plan);
        completeOpen(owner, failed, "Неудачная попытка");
        assertThat(plans.find(owner, plan).plan().status()).isEqualTo("ACTIVE");
        long successful = attempts.start(owner, finalTest, UUID.randomUUID(), plan);
        completeOpen(owner, successful);
        assertThat(plans.find(owner, plan).plan().status()).isEqualTo("ACTIVE");
        assertThat(plans.find(owner, plan).plan().finalAttemptId()).isNull();
        assertThat(attempts.result(owner, failed).attempt().score()).isEqualByComparingTo("0");
    }

    private void completeOpen(long owner, long attempt) {
        completeOpen(owner, attempt, "Проверочный ответ кандидата");
    }

    @Test
    void standaloneInterviewAcceptsTextAndQueuesEvaluationWithoutAPlan() throws Exception {
        String candidate = "text_interview_" + unique();
        register(candidate);
        long owner = id("SELECT id FROM users WHERE username=?", candidate);
        long direction = planDirection();
        long chapter = id("INSERT INTO chapters(direction_id,name,sort_order) VALUES (?,'Основы',1) RETURNING id", direction);
        long topic = id("INSERT INTO topics(chapter_id,name,level_amount,sort_order) VALUES (?,'Объяснения',10,1) RETURNING id", chapter);
        long test = planTest(direction, "DIRECTION", "MOCK");
        jdbc.update("UPDATE tests SET title='Интервью с текстовым ответом' WHERE id=?", test);
        closedQuestion(test, topic, 1);
        jdbc.update("""
                INSERT INTO questions(text,test_id,topic_id,difficulty,question_type_id,reference_answer,evaluation_criteria)
                VALUES ('Объясните свой подход',?,?,2,(SELECT id FROM question_types WHERE question_type='OPEN'),'Скрытый эталон','Критерии')
                """, test, topic);
        mvc.perform(get("/interview")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/interview").with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Интервью с текстовым ответом")));
        mvc.perform(post("/assessment/tests/{id}", test).with(user(candidate)).with(csrf())
                .param("key", UUID.randomUUID().toString())).andExpect(status().is3xxRedirection());
        long attempt = id("SELECT id FROM user_tests WHERE user_id=?", owner);
        var question = attempts.view(owner, attempt).question();
        assertThat(attempts.view(owner, attempt).attempt().planId()).isNull();
        mvc.perform(get("/assessment/attempts/{id}", attempt).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Отправить на оценку")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("Скрытый эталон"))));
        mvc.perform(post("/assessment/attempts/{id}/answer", attempt).with(user(candidate)).with(csrf())
                .param("question", Long.toString(question.id())).param("answer", "Ответ своими словами")
                .param("evaluate", "true")).andExpect(status().is3xxRedirection());
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10)).until(() -> {
            var pending = dialogue.pending(owner, attempt);
            return pending != null && pending.unanswered() != null && !pending.busy();
        });
        var pending = dialogue.pending(owner, attempt);
        mvc.perform(post("/assessment/attempts/{id}/clarification", attempt).with(user(candidate)).with(csrf())
                .param("item", Long.toString(pending.item())).param("clarification", Long.toString(pending.unanswered().id()))
                .param("answer", "Ответ на уточнение").param("evaluate", "true")).andExpect(status().is3xxRedirection());
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10)).until(() ->
                "COMPLETED".equals(attempts.view(owner, attempt).attempt().status()));
        mvc.perform(get("/assessment/attempts/{id}/result", attempt).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Демонстрационный разбор")))
                .andExpect(content().string(containsString("90.00%")))
                .andExpect(content().string(containsString("80.00%")));
        assertThat(plans.list(owner)).isEmpty();
    }

    private void completeOpen(long owner, long attempt, String answer) {
        for (int step = 0; step < 100; step++) {
            var view = attempts.view(owner, attempt);
            if ("COMPLETED".equals(view.attempt().status())) return;
            var pending = dialogue.pending(owner, attempt);
            if (pending == null) {
                attempts.answer(owner, attempt, view.question().id(), List.of(), answer);
            } else if (pending.unanswered() != null) {
                dialogue.answerClarification(owner, attempt, pending.item(), pending.unanswered().id(), answer);
            } else {
                dialogue.process(owner, attempt, pending.item(), pending.nonce());
            }
        }
        throw new AssertionError("Открытая попытка не завершилась");
    }

    @Test
    void completesDiagnosticAndAwardsOnlyTheTwoConfirmedTopics() throws Exception {
        String candidate = "diagnostic_" + unique();
        register(candidate);
        long owner = id("SELECT id FROM users WHERE username=?", candidate);
        long direction = demoDirection();
        long test = id("SELECT id FROM tests WHERE target_direction_id=? AND test_type='DIAGNOSTIC'", direction);
        var topics = jdbc.queryForList("""
                SELECT p.id FROM topics p JOIN chapters c ON c.id=p.chapter_id
                WHERE c.direction_id=? ORDER BY c.sort_order,p.sort_order
                """, Long.class, direction);
        mvc.perform(get("/assessment/directions/{id}", direction).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Входная диагностика")));
        mvc.perform(get("/assessment/tests/{id}", test).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Начать новую попытку")));
        long attempt = attempts.start(owner, test, UUID.randomUUID());
        var url = "/assessment/attempts/" + attempt;
        mvc.perform(post(url + "/finish").with(user(candidate)).with(csrf())).andExpect(status().isConflict());
        for (int position = 1; position <= 12; position++) {
            long item = attempts.view(owner, attempt).question().id();
            long topic = id("SELECT (question_snapshot->>'topicId')::bigint FROM session_answers WHERE id=?", item);
            boolean mastered = topic == topics.getFirst() || topic == topics.get(2);
            List<Long> selected = jdbc.queryForList("""
                    SELECT (option->>'id')::bigint FROM session_answers,
                        jsonb_array_elements(question_snapshot->'options') option
                    WHERE session_answers.id=? AND (option->>'correct')::boolean=?
                    LIMIT ?
                    """, Long.class, item, mastered, mastered ? 10 : 1);
            attempts.answer(owner, attempt, item, selected, null);
        }
        assertThat(attempts.view(owner, attempt).question()).isNull();
        assertThat(attempts.finish(owner, attempt)).isTrue();
        var result = attempts.result(owner, attempt);
        assertThat(result.initialLevel()).isEqualTo(20);
        assertThat(result.topics().stream().filter(row -> row.mastered()).map(row -> row.topic().id()))
                .containsExactly(topics.getFirst(), topics.get(2));
        mvc.perform(get(url + "/result").with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Начальный уровень")))
                .andExpect(content().string(containsString("Требует изучения")));

        // Simulate later cleanup/import issues and a change to the context used by the live strategy.
        jdbc.update("""
                UPDATE user_tests SET attempt_context=jsonb_set(attempt_context,'{minimumEvidence}','3')
                WHERE id=?
                """, attempt);
        jdbc.update("""
                UPDATE session_answers SET score=0,score_percentage=0,depth_percentage=0 WHERE user_test_id=?
                """, attempt);
        jdbc.update("""
                INSERT INTO session_answers(question_id,user_test_id,question_snapshot,position)
                SELECT question_id,user_test_id,
                    question_snapshot || '{"text":"Не выдавался","options":[{"id":999,"text":"Скрытый ключ","correct":true}]}'::jsonb,
                    NULL FROM session_answers WHERE user_test_id=? AND position=1
                """, attempt);
        jdbc.update("""
                INSERT INTO session_answers(question_id,user_test_id,question_snapshot,position)
                SELECT question_id,user_test_id,
                    question_snapshot || '{"text":"Остался без ответа","options":[{"id":999,"text":"Скрытый ключ","correct":true}]}'::jsonb,
                    100 FROM session_answers WHERE user_test_id=? AND position=1
                """, attempt);
        var reread = attempts.result(owner, attempt);
        assertThat(reread.initialLevel()).isEqualTo(20);
        assertThat(reread.topics()).isEqualTo(result.topics());
        assertThat(reread.feedback()).hasSize(12);
        mvc.perform(get(url + "/result").with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Скрытый ключ"))))
                .andExpect(content().string(not(containsString("Не выдавался"))))
                .andExpect(content().string(not(containsString("Остался без ответа"))));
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

    @Test
    void planProgressUsesTheFrozenFiveTopicSequenceAndFinishesOnlyOnSuccessfulFinal() throws Exception {
        String candidate = "plan_" + unique();
        String other = "plan_other_" + unique();
        register(candidate);
        register(other);
        long owner = id("SELECT id FROM users WHERE username=?", candidate);
        long direction = planDirection();
        long chapter = id("INSERT INTO chapters(name,direction_id,sort_order) VALUES ('Раздел',?,1) RETURNING id", direction);
        var topics = new java.util.ArrayList<Long>();
        var thematic = new java.util.ArrayList<Long>();
        long diagnostic = planTest(direction, "DIRECTION", "DIAGNOSTIC");
        long practice = planTest(direction, "DIRECTION", "PRACTICE");
        long mock = planTest(direction, "DIRECTION", "MOCK");
        long finalTest = planTest(direction, "DIRECTION", "FINAL");
        for (int position = 1; position <= 5; position++) {
            long topic = id("""
                    INSERT INTO topics(name,chapter_id,level_amount,sort_order) VALUES (?,?,10,?) RETURNING id
                    """, "Тема " + position, chapter, position);
            topics.add(topic);
            long test = planTest(topic, "TOPIC", "TOPIC_INTERVIEW");
            thematic.add(test);
            for (int difficulty = 1; difficulty <= 3; difficulty++) closedQuestion(diagnostic, topic, difficulty);
            for (int difficulty = 1; difficulty <= 2; difficulty++) closedQuestion(test, topic, difficulty);
            closedQuestion(mock, topic, 1);
            closedQuestion(finalTest, topic, 1);
            long material = id("""
                    INSERT INTO materials(topic_id,title,content_file) VALUES (?,'Памятка','demo/java-core.txt') RETURNING id
                    """, topic);
            mvc.perform(get("/catalog/materials/{id}", material).with(user(candidate))).andExpect(status().isOk());
        }
        closedQuestion(practice, topics.get(1), 1);

        long plan;
        try (var workers = Executors.newFixedThreadPool(2)) {
            var together = new CountDownLatch(1);
            var first = workers.submit(() -> { together.await(); return plans.start(owner, direction); });
            var second = workers.submit(() -> { together.await(); return plans.start(owner, direction); });
            together.countDown();
            plan = first.get(10, TimeUnit.SECONDS);
            assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(plan);
        }
        assertThat(id("SELECT count(*) FROM user_plans WHERE user_id=? AND direction_id=?", owner, direction)).isEqualTo(1);
        assertThat(plans.start(owner, direction)).isEqualTo(plan);
        long anotherDirection = planDirection();
        long anotherChapter = id("INSERT INTO chapters(name,direction_id,sort_order) VALUES ('Другой раздел',?,1) RETURNING id", anotherDirection);
        jdbc.update("INSERT INTO topics(name,chapter_id,sort_order,level_amount) VALUES ('Другая тема',?,1,5)", anotherChapter);
        assertThat(plans.start(owner, anotherDirection)).isNotEqualTo(plan);
        assertThat(plans.list(owner)).hasSize(2);
        adminPost("/admin/chapters/" + chapter, "name", "Раздел", "directionId", anotherDirection, "sortOrder", "2")
                .andExpect(content().string(containsString("Тема используется в незавершённом плане")));
        mvc.perform(get("/plans/{id}", plan).with(user(other))).andExpect(status().isNotFound());
        mvc.perform(get("/plans/{id}", plan).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Входная диагностика")));
        mvc.perform(post("/assessment/tests/{id}", mock).with(user(candidate)).with(csrf())
                        .param("plan", "" + plan).param("key", UUID.randomUUID().toString())).andExpect(status().isForbidden());

        // Change the live weight and order before diagnosis. The existing plan must keep its original five topics.
        jdbc.update("UPDATE topics SET level_amount=25,sort_order=9 WHERE id=?", topics.getFirst());
        jdbc.update("INSERT INTO topics(name,chapter_id,sort_order,level_amount) VALUES ('Новая тема',?,8,20)", chapter);
        long diagnosticAttempt = attempts.start(owner, diagnostic, UUID.randomUUID(), plan);
        assertThat(attempts.start(owner, diagnostic, UUID.randomUUID(), plan)).isEqualTo(diagnosticAttempt);
        mvc.perform(get("/account").param("plan", "" + plan).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Продолжить попытку")))
                .andExpect(content().string(containsString("/assessment/attempts/" + diagnosticAttempt)));
        fillPlanAttempt(owner, diagnosticAttempt, topic -> topic == topics.getFirst() || topic == topics.get(2));
        assertThat(attempts.finish(owner, diagnosticAttempt)).isTrue();
        assertThat(attempts.finish(owner, diagnosticAttempt)).isTrue();
        var active = plans.find(owner, plan);
        mvc.perform(get("/plans/{id}", plan).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Проверить знания")))
                .andExpect(content().string(containsString("/assessment/tests/" + thematic.get(1) + "?plan=" + plan)));
        assertThat(active.plan().initialLevel()).isEqualTo(20);
        assertThat(active.progress().current()).isEqualTo(20);
        assertThat(active.plan().targetLevel()).isEqualTo(50);
        assertThat(active.progress().topics().stream().map(row -> row.topic().id())).containsExactlyElementsOf(topics);
        assertThat(active.progress().topics().get(2).status()).isEqualTo(Status.DIAGNOSTIC_PASSED);
        assertThat(active.progress().topics().get(1).accessible()).isTrue();
        assertThat(active.progress().topics().get(3).accessible()).isFalse();
        mvc.perform(post("/assessment/tests/{id}", thematic.get(3)).with(user(candidate)).with(csrf())
                        .param("plan", "" + plan).param("key", UUID.randomUUID().toString())).andExpect(status().isForbidden());
        mvc.perform(post("/assessment/tests/{id}", thematic.get(1)).with(user(candidate)).with(csrf())
                        .param("key", UUID.randomUUID().toString())).andExpect(status().isForbidden());
        mvc.perform(get("/assessment/tests/{id}", finalTest).with(user(candidate)).param("plan", "" + plan))
                .andExpect(status().isForbidden());
        mvc.perform(post("/assessment/tests/{id}", diagnostic).with(user(candidate)).with(csrf())
                        .param("plan", "" + plan).param("key", UUID.randomUUID().toString())).andExpect(status().isForbidden());

        finishPlanTest(owner, plan, practice, true);
        long mockAttempt = finishPlanTest(owner, plan, mock, true);
        mvc.perform(get("/assessment/attempts/{id}/result", mockAttempt).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Сильная сторона")));
        mvc.perform(get("/analytics").with(user(candidate)).param("plan",""+plan).param("type","MOCK"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("100.00%")));
        assertThat(plans.find(owner, plan).progress().current()).isEqualTo(20);
        assertThat(plans.find(owner, plan).plan().status()).isEqualTo("ACTIVE");
        var openTest = planTest(topics.get(1), "TOPIC", "TOPIC_INTERVIEW");
        for (int i = 0; i < 2; i++) jdbc.update("""
                INSERT INTO questions(text,test_id,topic_id,difficulty,question_type_id,reference_answer,evaluation_criteria)
                VALUES ('Открытый вопрос',?,?,1,(SELECT id FROM question_types WHERE question_type='OPEN'),'Эталон','Критерии')
                """, openTest, topics.get(1));
        long pending = attempts.start(owner, openTest, UUID.randomUUID(), plan);
        for (int i = 0; i < 2; i++) {
            long item = attempts.view(owner, pending).question().id();
            attempts.answer(owner, pending, item, List.of(), "Текст кандидата");
        }
        assertThat(attempts.finish(owner, pending)).isFalse();
        assertThat(plans.find(owner, plan).progress().topics().get(1).status()).isEqualTo(Status.NOT_STARTED);
        assertThat(plans.find(owner, plan).progress().current()).isEqualTo(20);

        finishPlanTest(owner, plan, thematic.get(1), true);
        assertThat(plans.find(owner, plan).progress().topics().get(3).accessible()).isTrue();
        assertThat(plans.find(owner, plan).progress().current()).isEqualTo(30);
        finishPlanTest(owner, plan, thematic.get(1), false);
        finishPlanTest(owner, plan, thematic.getFirst(), true);
        var repeated = plans.find(owner, plan);
        assertThat(repeated.plan().initialLevel()).isEqualTo(20);
        assertThat(repeated.progress().current()).isEqualTo(30);
        assertThat(repeated.progress().topics().get(1).best()).isEqualByComparingTo("100.00");
        assertThat(repeated.progress().topics().get(1).latest()).isEqualByComparingTo("0.00");
        assertThat(id("SELECT count(*) FROM plan_progress_events WHERE user_plan_id=? AND topic_id=?",
                plan,topics.get(1))).isEqualTo(1);

        finishPlanTest(owner, plan, thematic.get(3), true);
        assertThat(plans.find(owner, plan).progress().current()).isEqualTo(40);
        finishPlanTest(owner, plan, thematic.get(4), true);
        assertThat(plans.find(owner, plan).progress().allMastered()).isTrue();
        assertThat(plans.find(owner, plan).plan().status()).isEqualTo("ACTIVE");
        finishPlanTest(owner, plan, finalTest, false);
        assertThat(plans.find(owner, plan).plan().status()).isEqualTo("ACTIVE");
        assertThat(plans.find(owner, plan).progress().current()).isEqualTo(50);
        long succeeded = finishPlanTest(owner, plan, finalTest, true);
        assertThat(attempts.finish(owner, succeeded)).isTrue();
        var complete = plans.find(owner, plan);
        assertThat(complete.plan().status()).isEqualTo("COMPLETED");
        assertThat(complete.plan().finalAttemptId()).isEqualTo(succeeded);
        assertThat(complete.plan().completedAt()).isNotNull();
        assertThat(complete.plan().initialLevel()).isEqualTo(20);
        assertThat(complete.progress().current()).isEqualTo(50);
        assertThat(id("SELECT sum(earned_levels) FROM plan_progress_events WHERE user_plan_id=?",plan)).isEqualTo(50);
        assertThat(attempts.result(owner, succeeded).topics()).hasSize(5);
        jdbc.update("UPDATE topics SET level_amount=75 WHERE id=?", topics.getLast());
        assertThat(plans.find(owner, plan)).isEqualTo(complete);
        assertThat(id("SELECT sum(earned_levels) FROM plan_progress_events WHERE user_plan_id=?",plan)).isEqualTo(50);
        mvc.perform(get("/plans/{id}", plan).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Подготовка завершена")));
        mvc.perform(get("/plans").with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Завершённые")));
    }

    private long planDirection() {
        return id("INSERT INTO directions (name,level_id) VALUES (?,(SELECT min(id) FROM levels)) RETURNING id",
                "План " + unique());
    }

    @Test
    void personalAnalyticsUsesOwnedCompletedEvidenceAndEscapesSavedRecommendations() throws Exception {
        String candidate = "cabinet_" + unique();
        String stranger = "foreign_" + unique();
        register(candidate);
        register(stranger);
        long owner = id("SELECT id FROM users WHERE username=?",candidate);
        mvc.perform(get("/account").with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Подготовка ещё не началась")));
        mvc.perform(get("/analytics").with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("завершённых проверок нет")));
        mvc.perform(get("/admin/analytics").with(user(candidate))).andExpect(status().isForbidden());
        mvc.perform(get("/admin/analytics").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());

        long direction = planDirection();
        long chapter = id("INSERT INTO chapters(direction_id,name,sort_order) VALUES (?,'Статистика',1) RETURNING id",direction);
        long topic = id("INSERT INTO topics(chapter_id,name,level_amount,sort_order) VALUES (?,'Аналитика',10,1) RETURNING id",chapter);
        long test = planTest(direction,"DIRECTION","PRACTICE");
        closedQuestion(test,topic,1);
        long passed = attempts.start(owner,test,UUID.randomUUID());
        long failed = attempts.start(owner,test,UUID.randomUUID());
        attempts.start(owner,test,UUID.randomUUID());
        var correct = jdbc.queryForList("SELECT id FROM question_answers WHERE is_correct AND question_id=(SELECT id FROM questions WHERE test_id=?)",Long.class,test);
        var wrong = jdbc.queryForList("SELECT id FROM question_answers WHERE NOT is_correct AND question_id=(SELECT id FROM questions WHERE test_id=?)",Long.class,test);
        attempts.answer(owner,passed,attempts.view(owner,passed).question().id(),correct,null);
        attempts.answer(owner,failed,attempts.view(owner,failed).question().id(),wrong,null);
        attempts.finish(owner,passed);
        attempts.finish(owner,failed);
        mvc.perform(get("/analytics").param("direction",""+direction).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("50.00%")))
                .andExpect(content().string(containsString("Оценённых открытых ответов пока нет")));
        mvc.perform(get("/assessment/attempts").param("status","IN_PROGRESS").with(user(candidate)))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Продолжить")));
        mvc.perform(get("/assessment/compare").param("first",""+passed).param("second",""+failed).with(user(candidate)))
                .andExpect(status().isOk()).andExpect(content().string(containsString("-100.00 п. п.")));
        jdbc.update("""
                UPDATE session_answers SET question_snapshot=jsonb_set(question_snapshot,'{text}',to_jsonb('Исправленная формулировка'::text))
                WHERE user_test_id=?
                """, failed);
        mvc.perform(get("/assessment/compare").param("first",""+passed).param("second",""+failed).with(user(candidate)))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Условия проверок различаются")));
        mvc.perform(get("/assessment/compare").param("first",""+passed).param("second",""+failed).with(user(stranger)))
                .andExpect(status().isNotFound());
        long otherDirection = planDirection();
        long otherChapter = id("INSERT INTO chapters(direction_id,name,sort_order) VALUES (?,'Другое направление',1) RETURNING id", otherDirection);
        long otherTopic = id("INSERT INTO topics(chapter_id,name,level_amount,sort_order) VALUES (?,'Другая тема',10,1) RETURNING id", otherChapter);
        long otherTest = planTest(otherDirection, "DIRECTION", "PRACTICE");
        jdbc.update("UPDATE tests SET title='Проверка из другого направления' WHERE id=?", otherTest);
        closedQuestion(otherTest, otherTopic, 1);
        long otherAttempt = attempts.start(owner, otherTest, UUID.randomUUID());
        fillPlanAttempt(owner, otherAttempt, ignored -> true);
        assertThat(attempts.finish(owner, otherAttempt)).isTrue();
        mvc.perform(get("/assessment/compare").param("first",""+passed).param("second",""+otherAttempt).with(user(candidate)))
                .andExpect(status().isBadRequest()).andExpect(content().string(containsString("одного направления")));
        mvc.perform(get("/assessment/compare").param("direction",""+direction).param("type","PRACTICE").with(user(candidate)))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Первая попытка")))
                .andExpect(content().string(containsString("Аналитика")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("Проверка из другого направления"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("Другая тема"))));
        long plan = plans.start(owner,direction);
        for (String page : List.of("/account","/analytics","/recommendations","/assessment/attempts")) {
            mvc.perform(get(page).param("plan",""+plan).with(user(stranger))).andExpect(status().isNotFound());
        }
        plans.start(owner,demoDirection());
        mvc.perform(get("/account").param("plan",""+plan).with(user(candidate)))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Целевой уровень")));

        long openTest = planTest(direction,"DIRECTION","PRACTICE");
        jdbc.update("""
                INSERT INTO questions(text,test_id,topic_id,difficulty,question_type_id,reference_answer,evaluation_criteria)
                VALUES ('Вопрос оценки',?,?,2,(SELECT id FROM question_types WHERE question_type='OPEN'),'Закрытый эталон','Критерии')
                """,openTest,topic);
        long evaluated = attempts.start(owner,openTest,UUID.randomUUID());
        long item = attempts.view(owner,evaluated).question().id();
        attempts.answer(owner,evaluated,item,List.of(),"Ответ");
        jdbc.update("UPDATE user_tests SET ai_mode='OPENROUTER' WHERE id=?",evaluated);
        jdbc.update("""
                UPDATE session_answers SET score=68,score_percentage=80,depth_percentage=50,evaluated_at=now(),
                  evaluation_detail='{"mode":"OPENROUTER","model":"offline-fixture","evaluation":{"feedback":"<script>judge</script>",
                    "strengths":["Сильная сторона"],"mistakes":["Ошибка"],"missingConcepts":[],"recommendations":["Совет"]}}'::jsonb
                WHERE id=?
                """,item);
        attempts.finish(owner,evaluated);
        jdbc.update("""
                INSERT INTO interview_ai_calls(id,user_test_id,session_answer_id,operation,mode,model,prompt_version,
                                               status,expires_at,finished_at,cost,reserved_cost)
                VALUES (gen_random_uuid(),?,?,'EVALUATE','OPENROUTER','analytics-fixture','v1','DONE',now(),now(),0.012345,0.06),
                       (gen_random_uuid(),?,?,'EVALUATE','OPENROUTER','analytics-fixture','v1','ERROR',now(),now(),null,0.06)
                """, evaluated,item,evaluated,item);
        mvc.perform(get("/admin/analytics").with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("$0.012345")))
                .andExpect(content().string(containsString("Без данных о цене")));
        mvc.perform(get("/recommendations").with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("&lt;script&gt;judge&lt;/script&gt;")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("Закрытый эталон"))));
        mvc.perform(get("/recommendations").with(user(stranger))).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("judge"))));
        mvc.perform(get("/analytics").param("topic",""+topic).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("56.00%")));
        jdbc.update("UPDATE user_tests SET ai_mode='MIXED' WHERE id=?",evaluated);
        mvc.perform(get("/analytics").param("topic",""+topic).with(user(candidate))).andExpect(status().isOk())
                .andExpect(content().string(containsString("50.00%")));
        assertThat(id("SELECT count(*) FROM interview_ai_calls WHERE user_test_id=?",evaluated)).isEqualTo(2);
    }

    @Test
    void reviewsSupportAllTargetsWithOwnerScopedEditingAndDeletion() throws Exception {
        String candidate = "reviews_" + unique();
        String stranger = "other_" + unique();
        register(candidate);
        register(stranger);
        long owner = id("SELECT id FROM users WHERE username=?",candidate);
        long direction = demoDirection();
        long chapter = id("SELECT min(id) FROM chapters WHERE direction_id=?",direction);
        long topic = id("SELECT min(id) FROM topics WHERE chapter_id=?",chapter);
        long test = id("SELECT min(id) FROM tests WHERE target_direction_id=?",direction);
        long plan = plans.start(owner,direction);
        var targets = java.util.Map.of("DIRECTION",direction,"CHAPTER",chapter,"TOPIC",topic,"TEST",test,"USER_PLAN",plan);
        for (var target : targets.entrySet()) {
            String url = "/reviews/" + target.getKey() + "/" + target.getValue();
            mvc.perform(post(url).with(user(candidate)).with(csrf())
                    .param("rate","4").param("comment","<script>review</script>")).andExpect(status().is3xxRedirection());
            mvc.perform(post(url).with(user(candidate)).with(csrf())
                    .param("rate","4").param("comment","Повторная публикация")).andExpect(status().isConflict());
            long review = id("SELECT id FROM user_review WHERE user_id=? AND target_type=? AND target_id=?",
                    owner,target.getKey(),target.getValue());
            mvc.perform(get(url).with(user(candidate))).andExpect(status().isOk())
                    .andExpect(content().string(containsString("&lt;script&gt;review&lt;/script&gt;")));
            mvc.perform(post(url + "/" + review + "/edit").with(user(stranger)).with(csrf())
                    .param("rate","2").param("comment","Чужой отзыв")).andExpect(status().isNotFound());
            mvc.perform(post(url + "/" + review + "/edit").with(user(candidate))
                    .param("rate","2").param("comment","Без CSRF")).andExpect(status().isForbidden());
            mvc.perform(post(url + "/" + review + "/edit").with(user(candidate)).with(csrf())
                    .param("rate","5").param("comment","Исправленный отзыв")).andExpect(status().is3xxRedirection());
            mvc.perform(post(url + "/" + review + "/delete").with(user(candidate)).with(csrf()))
                    .andExpect(status().is3xxRedirection());
        }
        mvc.perform(get("/reviews/USER_PLAN/" + plan).with(user(stranger))).andExpect(status().isNotFound());
        assertThat(id("SELECT count(*) FROM user_review WHERE user_id=?",owner)).isZero();
        jdbc.update("""
                INSERT INTO review_publications(user_id)
                SELECT ? FROM generate_series(1,5)
                """,owner);
        mvc.perform(post("/reviews/USER_PLAN/" + plan).with(user(candidate)).with(csrf())
                .param("rate","4").param("comment","Повторная публикация после удаления"))
                .andExpect(status().isTooManyRequests());
    }

    private long planTest(long target, String targetType, String mode) {
        return id("INSERT INTO tests(target_type,target_id,title,test_type) VALUES (?,?,?,?) RETURNING id",
                targetType, target, mode, mode);
    }

    private void closedQuestion(long test, long topic, int difficulty) {
        long question = id("""
                INSERT INTO questions(text,test_id,topic_id,difficulty,question_type_id)
                VALUES ('Закрытый вопрос',?,?,?,(SELECT id FROM question_types WHERE question_type='SINGLE'))
                RETURNING id
                """, test, topic, difficulty);
        jdbc.update("INSERT INTO question_answers(question_id,text,is_correct) VALUES (?,'Верно',true),(?,'Неверно',false)",
                question, question);
    }

    private long finishPlanTest(long owner, long plan, long test, boolean correct) {
        long attempt = attempts.start(owner, test, UUID.randomUUID(), plan);
        fillPlanAttempt(owner, attempt, topic -> correct);
        assertThat(attempts.finish(owner, attempt)).isTrue();
        return attempt;
    }

    private void fillPlanAttempt(long owner, long attempt, java.util.function.LongPredicate correct) {
        for (var question = attempts.view(owner, attempt).question(); question != null;
                question = attempts.view(owner, attempt).question()) {
            long topic = id("SELECT (question_snapshot->>'topicId')::bigint FROM session_answers WHERE id=?", question.id());
            long option = id("""
                    SELECT (value->>'id')::bigint FROM session_answers,jsonb_array_elements(question_snapshot->'options')
                    WHERE session_answers.id=? AND (value->>'correct')::boolean=?
                    LIMIT 1
                    """, question.id(), correct.test(topic));
            attempts.answer(owner, attempt, question.id(), List.of(option), null);
        }
    }

    private long id(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private static String unique() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }
}
