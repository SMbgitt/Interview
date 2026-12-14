package ru.interview.trainer.catalog;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReadingProgress {
    public enum State {
        UNOPENED("Не открывалось"), OPENED("Открыто, не дочитано"), READ("Прочитано");

        private final String label;

        State(String label) { this.label = label; }

        public String label() { return label; }
        public String css() { return name().toLowerCase(java.util.Locale.ROOT); }
    }

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public ReadingProgress(JdbcTemplate jdbc, NamedParameterJdbcTemplate named) {
        this.jdbc = jdbc;
        this.named = named;
    }

    public Map<Long, State> topics(long owner, Collection<Long> topicIds) {
        if (topicIds.isEmpty()) return Map.of();
        return named.query("""
                SELECT t.id, CASE
                    WHEN count(m.id) > 0 AND count(m.id)=count(r.read_at) THEN 'READ'
                    WHEN v.topic_id IS NOT NULL OR count(r.material_id) > 0 THEN 'OPENED'
                    ELSE 'UNOPENED' END AS state
                FROM topics t
                LEFT JOIN user_topic_visits v ON v.topic_id=t.id AND v.user_id=:owner
                LEFT JOIN materials m ON m.topic_id=t.id
                LEFT JOIN user_material_reading r ON r.material_id=m.id AND r.user_id=:owner
                WHERE t.id IN (:topics)
                GROUP BY t.id,v.topic_id
                """, Map.of("owner", owner, "topics", topicIds), rows -> {
            Map<Long, State> result = new LinkedHashMap<>();
            while (rows.next()) result.put(rows.getLong(1), State.valueOf(rows.getString(2)));
            return result;
        });
    }

    Map<Long, State> materials(long owner, long topic) {
        return jdbc.query("""
                SELECT r.material_id,r.read_at FROM user_material_reading r
                JOIN materials m ON m.id=r.material_id WHERE r.user_id=? AND m.topic_id=?
                """, rows -> {
            Map<Long, State> result = new LinkedHashMap<>();
            while (rows.next()) result.put(rows.getLong(1), rows.getObject(2) == null ? State.OPENED : State.READ);
            return result;
        }, owner, topic);
    }

    boolean isRead(long owner, long material) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM user_material_reading WHERE user_id=? AND material_id=? AND read_at IS NOT NULL)
                """, Boolean.class, owner, material));
    }

    void openTopic(long owner, long topic) {
        jdbc.update("""
                INSERT INTO user_topic_visits(user_id,topic_id) VALUES (?,?) ON CONFLICT DO NOTHING
                """, owner, topic);
    }

    @Transactional
    void openMaterial(long owner, long topic, long material) {
        openTopic(owner, topic);
        jdbc.update("""
                INSERT INTO user_material_reading(user_id,material_id) VALUES (?,?) ON CONFLICT DO NOTHING
                """, owner, material);
    }

    @Transactional
    void markMaterial(long owner, long topic, long material, boolean read) {
        openTopic(owner, topic);
        jdbc.update("""
                INSERT INTO user_material_reading(user_id,material_id,read_at)
                VALUES (?,?,CASE WHEN ? THEN now() END)
                ON CONFLICT (user_id,material_id) DO UPDATE SET read_at=excluded.read_at
                """, owner, material, read);
    }
}
