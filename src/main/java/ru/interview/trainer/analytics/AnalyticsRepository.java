package ru.interview.trainer.analytics;

import static ru.interview.trainer.analytics.AnalyticsData.*;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class AnalyticsRepository {
    private static final String DEMO = """
            (coalesce(t.ai_mode IN ('MOCK','MIXED'),false)
             OR EXISTS (SELECT 1 FROM interview_ai_calls c WHERE c.user_test_id=t.id AND c.mode='MOCK'))
            """;
    private static final String ATTEMPTS = """
            SELECT t.id,t.user_plan_id,(t.attempt_context->'test'->>'directionId')::bigint direction,
                   t.attempt_context->'test'->>'title' title,t.attempt_context->'test'->>'type' kind,
                   (t.attempt_context->'test'->>'targetId')::bigint target,
                   t.attempt_context->'program'->>'qualification' qualification,t.status,
                   coalesce(t.completed_at,t.started_at) date,t.final_score,t.scoring_version,t.attempt_context,
                   %s demo
            FROM user_tests t WHERE t.user_id=:owner AND t.attempt_context IS NOT NULL
            """.formatted(DEMO);
    private static final String FILTERED = """
            WITH attempts AS (%s), filtered AS (
                SELECT a.* FROM attempts a WHERE
                    (:plan::bigint IS NULL OR a.user_plan_id=:plan)
                    AND (:direction::bigint IS NULL OR a.direction=:direction)
                    AND (nullif(:qualification::text,'') IS NULL OR a.qualification=:qualification)
                    AND (nullif(:type::text,'') IS NULL OR a.kind=:type)
                    AND (nullif(:status::text,'') IS NULL OR a.status=:status)
                    AND (:from::date IS NULL OR a.date >= :from::date)
                    AND (:to::date IS NULL OR a.date < :to::date + interval '1 day')
                    AND (nullif(:query::text,'') IS NULL OR strpos(lower(a.title),lower(:query))>0)
                    AND (:id::bigint IS NULL OR a.id=:id)
                    AND (:demo OR NOT a.demo)
                    AND (:completed=false OR a.status='COMPLETED')
                    AND ((:topic::bigint IS NULL AND :chapter::bigint IS NULL) OR EXISTS (
                        SELECT 1 FROM session_answers s
                        JOIN topics tp ON tp.id=(s.question_snapshot->>'topicId')::bigint
                        LEFT JOIN user_plans p ON p.id=a.user_plan_id
                        LEFT JOIN LATERAL (
                            SELECT (item->>'chapterId')::bigint chapter FROM jsonb_array_elements(p.curriculum->'topics') item
                            WHERE (item->>'id')::bigint=tp.id
                        ) snapshot ON true
                        WHERE s.user_test_id=a.id AND s.position IS NOT NULL
                            AND (:topic::bigint IS NULL OR tp.id=:topic)
                            AND (:chapter::bigint IS NULL OR coalesce(snapshot.chapter,tp.chapter_id)=:chapter)
                    ))
            )
            """.formatted(ATTEMPTS);

    private final NamedParameterJdbcTemplate jdbc;
    AnalyticsRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

    List<Choice> directions() {
        return jdbc.query("SELECT id,name FROM directions ORDER BY name,id LIMIT 200",
                (r,i) -> new Choice(r.getLong(1),r.getString(2)));
    }

    List<Choice> chapters() {
        return jdbc.query("""
                SELECT c.id,d.name || ' / ' || c.name FROM chapters c JOIN directions d ON d.id=c.direction_id
                ORDER BY d.name,c.sort_order,c.id LIMIT 200
                """, (r,i) -> new Choice(r.getLong(1),r.getString(2)));
    }

    List<Choice> topicChoices() {
        return jdbc.query("""
                SELECT t.id,d.name || ' / ' || t.name FROM topics t JOIN chapters c ON c.id=t.chapter_id
                JOIN directions d ON d.id=c.direction_id ORDER BY d.name,c.sort_order,t.sort_order,t.id LIMIT 200
                """, (r,i) -> new Choice(r.getLong(1),r.getString(2)));
    }

    List<Choice> topicChoices(long direction) {
        return jdbc.query("""
                SELECT t.id,t.name FROM topics t JOIN chapters c ON c.id=t.chapter_id
                WHERE c.direction_id=:direction ORDER BY c.sort_order,t.sort_order,t.id LIMIT 200
                """, java.util.Map.of("direction",direction), (r,i) -> new Choice(r.getLong(1),r.getString(2)));
    }

    List<String> qualifications() {
        return jdbc.queryForList("SELECT name FROM levels ORDER BY rank,id LIMIT 200",java.util.Map.of(),String.class);
    }

    List<Attempt> attempts(long owner, Filter filter, boolean completed, boolean history, Long id, int limit) {
        return attempts(owner, filter, completed, history, id, limit, null);
    }

    List<Attempt> comparisonCandidates(long owner, Filter filter) {
        return attempts(owner, filter, true, false, null, 100, filter.demoIncluded());
    }

    private List<Attempt> attempts(long owner, Filter filter, boolean completed, boolean history, Long id, int limit,
                                   Boolean comparisonDemo) {
        String order = "score".equals(filter.sort()) ? "final_score DESC NULLS LAST,date DESC,id DESC"
                : "oldest".equals(filter.sort()) ? "date,id" : "date DESC,id DESC";
        var params = parameters(owner, filter, completed, history, id)
                .addValue("limit", limit).addValue("offset", filter.offset()).addValue("comparisonDemo", comparisonDemo);
        return jdbc.query(FILTERED + """
                , page AS (
                    SELECT * FROM filtered
                    WHERE :comparisonDemo::boolean IS NULL OR (demo=:comparisonDemo AND final_score IS NOT NULL)
                    ORDER BY %s LIMIT :limit OFFSET :offset
                )
                SELECT page.*, detail.* FROM page
                LEFT JOIN LATERAL (
                    SELECT round(sum(s.score_percentage * (s.question_snapshot->>'difficulty')::int)
                                FILTER (WHERE s.question_snapshot->>'type'='OPEN' AND s.score_percentage IS NOT NULL)
                            /nullif(sum((s.question_snapshot->>'difficulty')::int)
                                FILTER (WHERE s.question_snapshot->>'type'='OPEN' AND s.score_percentage IS NOT NULL),0),2) correctness,
                           round(sum(s.depth_percentage * (s.question_snapshot->>'difficulty')::int)
                                FILTER (WHERE s.question_snapshot->>'type'='OPEN' AND s.depth_percentage IS NOT NULL)
                            /nullif(sum((s.question_snapshot->>'difficulty')::int)
                                FILTER (WHERE s.question_snapshot->>'type'='OPEN' AND s.depth_percentage IS NOT NULL),0),2) depth,
                           count(*) FILTER (WHERE s.question_snapshot->>'type'='OPEN' AND s.score_percentage IS NOT NULL) open_count,
                           string_agg(DISTINCT s.evaluation_detail->>'model',', ') models,
                           string_agg(DISTINCT coalesce(snapshot.name, historic.name,tp.name),', '
                               ORDER BY coalesce(snapshot.name,historic.name,tp.name)) topics,
                           (SELECT string_agg(DISTINCT value,E'\\n' ORDER BY value)
                            FROM session_answers e
                            CROSS JOIN LATERAL jsonb_array_elements_text(e.evaluation_detail->'evaluation'->'mistakes')
                            WHERE e.user_test_id=page.id AND e.position IS NOT NULL AND e.answered_at IS NOT NULL) errors,
                           CASE WHEN :id::bigint IS NOT NULL THEN encode(sha256(convert_to(
                               jsonb_agg(jsonb_build_array(s.question_id,s.question_snapshot)
                                         ORDER BY s.question_id)::text,'UTF8')),'hex') END question_set,
                           round(sum(s.score*(s.question_snapshot->>'difficulty')::int)
                                 /nullif(sum((s.question_snapshot->>'difficulty')::int)
                                     FILTER (WHERE s.score IS NOT NULL),0),2) topic_score
                    FROM session_answers s LEFT JOIN topics tp ON tp.id=(s.question_snapshot->>'topicId')::bigint
                    LEFT JOIN user_plans p ON p.id=page.user_plan_id
                    LEFT JOIN LATERAL (
                        SELECT (item->>'chapterId')::bigint chapter,item->>'name' name
                        FROM jsonb_array_elements(p.curriculum->'topics') item
                        WHERE (item->>'id')::bigint=tp.id
                    ) snapshot ON true
                    LEFT JOIN LATERAL (
                        SELECT item->>'name' name FROM jsonb_array_elements(page.attempt_context->'topics') item
                        WHERE (item->>'id')::bigint=tp.id
                    ) historic ON true
                    WHERE s.user_test_id=page.id AND s.position IS NOT NULL AND s.answered_at IS NOT NULL
                       AND (:topic::bigint IS NULL OR tp.id=:topic)
                       AND (:chapter::bigint IS NULL OR coalesce(snapshot.chapter,tp.chapter_id)=:chapter)
                ) detail ON true ORDER BY %s
                """.formatted(order, order),
                params, (row, index) -> attempt(row));
    }

    Summary summary(long owner, Filter filter) {
        return jdbc.queryForObject(FILTERED + """
                SELECT count(final_score),count(final_score) FILTER (WHERE kind IN ('MOCK','FINAL','TOPIC_INTERVIEW')),
                       round(avg(final_score),2),max(final_score) FROM filtered
                """, parameters(owner, filter, true, false, null), (r, i) ->
                new Summary(r.getLong(1),r.getLong(2),r.getBigDecimal(3),r.getBigDecimal(4)));
    }

    List<Topic> topics(long owner, Filter filter) {
        return jdbc.query(FILTERED + """
                , scores AS (
                    SELECT a.id,a.date,tp.id topic,coalesce(snapshot.name,historic.name,tp.name) name,
                        (a.attempt_context->>'threshold')::int threshold,
                        round(sum(s.score*(s.question_snapshot->>'difficulty')::int)
                          /nullif(sum((s.question_snapshot->>'difficulty')::int),0),2) score
                    FROM filtered a JOIN session_answers s ON s.user_test_id=a.id
                    JOIN topics tp ON tp.id=(s.question_snapshot->>'topicId')::bigint
                    LEFT JOIN user_plans p ON p.id=a.user_plan_id
                    LEFT JOIN LATERAL (
                        SELECT (item->>'chapterId')::bigint chapter, item->>'name' name
                        FROM jsonb_array_elements(p.curriculum->'topics') item
                        WHERE (item->>'id')::bigint=tp.id
                    ) snapshot ON true
                    LEFT JOIN LATERAL (
                        SELECT item->>'name' name FROM jsonb_array_elements(a.attempt_context->'topics') item
                        WHERE (item->>'id')::bigint=tp.id
                    ) historic ON true
                    WHERE s.position IS NOT NULL AND s.answered_at IS NOT NULL AND s.score IS NOT NULL
                      AND (:topic::bigint IS NULL OR tp.id=:topic)
                      AND (:chapter::bigint IS NULL OR coalesce(snapshot.chapter,tp.chapter_id)=:chapter)
                    GROUP BY a.id,a.date,tp.id,snapshot.name,historic.name,a.attempt_context
                ), ranked AS (
                    SELECT *,count(*) OVER (PARTITION BY topic) n,max(score) OVER (PARTITION BY topic) best,
                        lead(score) OVER (PARTITION BY topic ORDER BY date DESC,id DESC) previous,
                        row_number() OVER (PARTITION BY topic ORDER BY date DESC,id DESC) place FROM scores
                )
                SELECT topic,name,n,best,score,score-previous,date,threshold
                FROM ranked WHERE place=1 ORDER BY name,topic LIMIT 200
                """, parameters(owner, filter, true, false, null), (r, i) -> new Topic(r.getLong(1),
                r.getString(2),r.getLong(3),r.getBigDecimal(4),r.getBigDecimal(5),r.getBigDecimal(6),
                r.getObject(7, OffsetDateTime.class),r.getObject(8,Integer.class)));
    }

    List<Recommendation> recommendations(long owner, Filter filter, int limit) {
        return jdbc.query(FILTERED + """
                SELECT a.id,tp.id,a.attempt_context->'program'->>'direction',coalesce(snapshot.chapter_name,ch.name),
                    coalesce(snapshot.topic_name,tp.name),a.title,s.question_snapshot->>'text',
                    coalesce(s.evaluated_at,a.date),s.score,e->>'feedback',
                    array(select jsonb_array_elements_text(e->'strengths')),
                    array(select jsonb_array_elements_text(e->'mistakes')),
                    array(select jsonb_array_elements_text(e->'missingConcepts')),
                    array(select jsonb_array_elements_text(e->'recommendations'))
                FROM filtered a JOIN session_answers s ON s.user_test_id=a.id
                JOIN topics tp ON tp.id=(s.question_snapshot->>'topicId')::bigint
                JOIN chapters ch ON ch.id=tp.chapter_id
                LEFT JOIN user_plans p ON p.id=a.user_plan_id
                LEFT JOIN LATERAL (
                    SELECT (item->>'chapterId')::bigint chapter,item->>'chapter' chapter_name,item->>'name' topic_name
                    FROM jsonb_array_elements(p.curriculum->'topics') item WHERE (item->>'id')::bigint=tp.id
                ) snapshot ON true
                CROSS JOIN LATERAL (SELECT s.evaluation_detail->'evaluation' AS e) detail
                WHERE s.position IS NOT NULL AND s.answered_at IS NOT NULL
                    AND s.evaluation_detail->>'mode' IN ('OPENROUTER','DEEPSEEK')
                    AND (:topic::bigint IS NULL OR tp.id=:topic)
                    AND (:chapter::bigint IS NULL OR coalesce(snapshot.chapter,ch.id)=:chapter)
                ORDER BY coalesce(s.evaluated_at,a.date) DESC,s.id DESC LIMIT :limit OFFSET :offset
                """, parameters(owner, filter, true, false, null).addValue("limit",limit)
                .addValue("offset",filter.offset()), (r, i) -> new Recommendation(r.getLong(1),r.getLong(2),
                r.getString(3),r.getString(4),r.getString(5),r.getString(6),r.getString(7),
                r.getObject(8,OffsetDateTime.class),r.getBigDecimal(9),r.getString(10),
                array(r,11),array(r,12),array(r,13),array(r,14)));
    }

    List<Level> levels(long owner, long plan) {
        return jdbc.query("""
                SELECT e.occurred_at,sum(e.earned_levels)::int,
                       max(p.start_level) OVER () +
                        coalesce(sum(sum(e.earned_levels) FILTER (WHERE e.event_type='COMPLETED'))
                           OVER (ORDER BY e.occurred_at,e.user_test_id),0)::int
                FROM plan_progress_events e JOIN user_plans p ON p.id=e.user_plan_id
                WHERE p.user_id=:owner AND p.id=:plan AND NOT p.demo_history
                GROUP BY e.occurred_at,e.user_test_id,p.start_level ORDER BY e.occurred_at,e.user_test_id LIMIT 200
                """, new MapSqlParameterSource("owner",owner).addValue("plan",plan),
                (r, i) -> new Level(r.getObject(1,OffsetDateTime.class),r.getInt(2),r.getInt(3)));
    }

    private static Attempt attempt(ResultSet r) throws SQLException {
        return new Attempt(r.getLong("id"),r.getObject("user_plan_id",Long.class),r.getLong("direction"),
                r.getString("title"),r.getString("kind"),r.getString("qualification"),r.getString("status"),
                r.getObject("date",OffsetDateTime.class),r.getBigDecimal("final_score"),r.getString("scoring_version"),
                r.getBoolean("demo"),r.getBigDecimal("correctness"),r.getBigDecimal("depth"),r.getString("models"),
                r.getString("topics"),r.getString("errors"),r.getString("question_set"),r.getLong("open_count"),
                r.getBigDecimal("topic_score"),r.getObject("target",Long.class));
    }

    private static List<String> array(ResultSet r, int column) throws SQLException {
        return Arrays.asList((String[]) r.getArray(column).getArray());
    }

    private static MapSqlParameterSource parameters(long owner, Filter f, boolean completed, boolean history, Long id) {
        return new MapSqlParameterSource("owner",owner).addValue("id",id).addValue("plan",f.plan())
                .addValue("direction",f.direction()).addValue("qualification",f.qualification())
                .addValue("chapter",f.chapter()).addValue("topic",f.topic()).addValue("type",f.type())
                .addValue("status",f.status()).addValue("from",f.from()).addValue("to",f.to())
                .addValue("query",f.q()).addValue("demo",history || f.demoIncluded()).addValue("completed",completed);
    }
}
