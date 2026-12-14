CREATE TABLE user_topic_visits (
    user_id bigint NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    topic_id bigint NOT NULL REFERENCES topics(id) ON DELETE CASCADE,
    PRIMARY KEY (user_id,topic_id)
);
CREATE INDEX user_topic_visits_topic_idx ON user_topic_visits(topic_id);

CREATE TABLE user_material_reading (
    user_id bigint NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    material_id bigint NOT NULL REFERENCES materials(id) ON DELETE CASCADE,
    read_at timestamptz,
    PRIMARY KEY (user_id,material_id)
);
CREATE INDEX user_material_reading_material_idx ON user_material_reading(material_id);
