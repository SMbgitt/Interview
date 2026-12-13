CREATE TABLE review_publications (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id bigint NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    published_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX review_publications_owner_time_idx ON review_publications(user_id,published_at DESC);
