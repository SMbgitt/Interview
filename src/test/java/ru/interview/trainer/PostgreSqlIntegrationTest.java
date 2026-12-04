package ru.interview.trainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
class PostgreSqlIntegrationTest {

    private static final long MISSING_ID = Long.MAX_VALUE;
    private static PostgreSQLContainer<?> postgres;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private DataSourceProperties database;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Flyway flyway;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        String externalUrl = System.getenv("TEST_JDBC_URL");
        if (externalUrl != null && !externalUrl.isBlank()) {
            registry.add("spring.datasource.url", () -> externalUrl);
            registry.add("spring.datasource.username", () -> System.getenv("TEST_DB_USER"));
            registry.add("spring.datasource.password", () -> System.getenv("TEST_DB_PASSWORD"));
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
    void appliesAndValidatesFlywayMigrations() {
        flyway.validate();

        assertThat(jdbc.queryForObject("SELECT version()", String.class))
                .startsWith("PostgreSQL 17.");
        assertThat(jdbc.queryForList("""
                SELECT version FROM flyway_schema_history
                WHERE success AND version IS NOT NULL ORDER BY installed_rank
                """, String.class)).containsExactly("1", "2", "3", "4", "5");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM information_schema.tables
                WHERE table_schema = current_schema()
                    AND table_type = 'BASE TABLE'
                    AND table_name <> 'flyway_schema_history'
                """, Integer.class)).isEqualTo(18);
        assertThat(jdbc.queryForList("SELECT question_type FROM question_types", String.class))
                .containsExactlyInAnyOrder("SINGLE", "MULTIPLE", "OPEN");
    }

    @ParameterizedTest
    @CsvSource({"tests,DIRECTION", "tests,CHAPTER", "tests,TOPIC",
            "user_review,DIRECTION", "user_review,CHAPTER", "user_review,TOPIC",
            "user_review,TEST", "user_review,USER_PLAN"})
    @Transactional
    void rejectsMissingTargetOnInsert(String source, String targetType) {
        long userId = source.equals("user_review") ? insertUser() : 0;
        assertForeignKeyViolation(() -> insertReference(source, targetType, MISSING_ID, userId));
    }

    @ParameterizedTest
    @CsvSource({"tests,DIRECTION", "tests,CHAPTER", "tests,TOPIC",
            "user_review,DIRECTION", "user_review,CHAPTER", "user_review,TOPIC",
            "user_review,TEST", "user_review,USER_PLAN"})
    @Transactional
    void acceptsValidTargetAndPreventsItsDeletion(String source, String targetType) {
        Target target = createTarget(targetType);
        insertReference(source, targetType, target.id(), target.userId());

        assertForeignKeyViolation(() -> jdbc.update(
                "DELETE FROM " + target.table() + " WHERE id = ?", target.id()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"tests", "user_review"})
    @Transactional
    void rejectsRetargetingToMissingRow(String source) {
        Target target = createTarget("DIRECTION");
        long referenceId = insertReference(source, "DIRECTION", target.id(), target.userId());

        assertForeignKeyViolation(() -> jdbc.update(
                "UPDATE " + source + " SET target_type = 'TOPIC', target_id = ? WHERE id = ?",
                MISSING_ID, referenceId));
    }

    @Test
    @Transactional
    void allowsDeletingTargetAfterRemovingItsReferences() {
        Target target = createTarget("TOPIC");
        long testId = insertReference("tests", "TOPIC", target.id(), target.userId());
        long reviewId = insertReference("user_review", "TOPIC", target.id(), target.userId());

        jdbc.update("DELETE FROM tests WHERE id = ?", testId);
        jdbc.update("DELETE FROM user_review WHERE id = ?", reviewId);
        assertThat(jdbc.update("DELETE FROM topics WHERE id = ?", target.id())).isEqualTo(1);
    }

    @Test
    void rejectsTruncatingPlansWithoutReviews() throws SQLException {
        // Hikari can evict connections on SQLSTATE 0A000, so use an unpooled connection.
        try (Connection connection = DriverManager.getConnection(
                database.getUrl(), database.getUsername(), database.getPassword());
             var statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            try {
                SQLException error = assertThrows(SQLException.class, () -> statement.execute("""
                        TRUNCATE user_plans, user_tests, user_topic_progress,
                            session_answers, answer_recommendation, selected_answers
                        """));
                assertThat(error.getSQLState()).isEqualTo("0A000");
                assertThat(error.getMessage()).contains("user_review");
            } finally {
                connection.rollback();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"tests", "user_review"})
    void preventsDeletionWhenReferenceCommitsAfterSnapshot(String source) throws SQLException {
        Target target = createTarget("DIRECTION");
        try (Connection deletingTransaction = dataSource.getConnection()) {
            deletingTransaction.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            deletingTransaction.setAutoCommit(false);
            try {
                // Establish the snapshot before the reference commits through a separate connection.
                try (var snapshot = deletingTransaction.prepareStatement(
                        "SELECT id FROM directions WHERE id = ?")) {
                    snapshot.setLong(1, target.id());
                    try (var rows = snapshot.executeQuery()) {
                        assertThat(rows.next()).isTrue();
                    }
                }
                insertReference(source, "DIRECTION", target.id(), target.userId());

                try (var delete = deletingTransaction.prepareStatement(
                        "DELETE FROM directions WHERE id = ?")) {
                    delete.setLong(1, target.id());
                    SQLException error = assertThrows(SQLException.class, delete::executeUpdate);
                    assertThat(error.getSQLState()).isIn("23503", "40001");
                }
            } finally {
                deletingTransaction.rollback();
            }
            assertThat(jdbc.queryForObject("SELECT count(*) FROM directions WHERE id = ?",
                    Integer.class, target.id())).isEqualTo(1);
        } finally {
            jdbc.update("DELETE FROM " + source + " WHERE target_type = 'DIRECTION' AND target_id = ?",
                    target.id());
            jdbc.update("DELETE FROM directions WHERE id = ?", target.id());
            jdbc.update("DELETE FROM levels WHERE id = ?", target.levelId());
            jdbc.update("DELETE FROM users WHERE id = ?", target.userId());
        }
    }

    private Target createTarget(String type) {
        long userId = insertUser();
        long levelId = insertId("INSERT INTO levels (name, rank) VALUES ('Junior', 1) RETURNING id");
        long directionId = insertId("""
                INSERT INTO directions (name, level_id) VALUES ('Java', ?) RETURNING id
                """, levelId);

        return switch (type) {
            case "DIRECTION" -> new Target("directions", directionId, userId, levelId);
            case "CHAPTER", "TOPIC" -> {
                long chapterId = insertId("""
                        INSERT INTO chapters (name, direction_id, sort_order)
                        VALUES ('Core', ?, 1) RETURNING id
                        """, directionId);
                if (type.equals("CHAPTER")) {
                    yield new Target("chapters", chapterId, userId, levelId);
                }
                long topicId = insertId("""
                        INSERT INTO topics (name, chapter_id, sort_order, level_amount)
                        VALUES ('Collections', ?, 1, 1) RETURNING id
                        """, chapterId);
                yield new Target("topics", topicId, userId, levelId);
            }
            case "TEST" -> new Target("tests",
                    insertReference("tests", "DIRECTION", directionId, userId), userId, levelId);
            case "USER_PLAN" -> new Target("user_plans", insertId("""
                    INSERT INTO user_plans (user_id, direction_id, target_level, status)
                    VALUES (?, ?, 1, 'DIAGNOSTIC') RETURNING id
                    """, userId, directionId), userId, levelId);
            default -> throw new IllegalArgumentException(type);
        };
    }

    private long insertUser() {
        return insertId("""
                INSERT INTO users (username, email, password_hash)
                VALUES (gen_random_uuid()::text, gen_random_uuid()::text || '@example.test', 'fixture')
                RETURNING id
                """);
    }

    private long insertReference(String source, String type, long targetId, long userId) {
        if (source.equals("tests")) {
            return insertId("""
                    INSERT INTO tests (target_type, target_id, title, test_type)
                    VALUES (?, ?, 'Practice', 'PRACTICE') RETURNING id
                    """, type, targetId);
        }

        return insertId("""
                INSERT INTO user_review (user_id, target_type, target_id, comment, rate)
                VALUES (?, ?, ?, 'Review', 5) RETURNING id
                """, userId, type, targetId);
    }

    private long insertId(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private static void assertForeignKeyViolation(Runnable operation) {
        var error = assertThrows(DataIntegrityViolationException.class, operation::run);
        assertThat(NestedExceptionUtils.getMostSpecificCause(error))
                .isInstanceOfSatisfying(SQLException.class,
                        sqlError -> assertThat(sqlError.getSQLState()).isEqualTo("23503"));
    }

    private record Target(String table, long id, long userId, long levelId) {
    }
}
