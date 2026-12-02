CREATE FUNCTION validate_target() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE found_id bigint;
BEGIN
 CASE NEW.target_type
 WHEN 'DIRECTION' THEN SELECT id INTO found_id FROM directions WHERE id=NEW.target_id FOR KEY SHARE;
 WHEN 'CHAPTER' THEN SELECT id INTO found_id FROM chapters WHERE id=NEW.target_id FOR KEY SHARE;
 WHEN 'TOPIC' THEN SELECT id INTO found_id FROM topics WHERE id=NEW.target_id FOR KEY SHARE;
 WHEN 'TEST' THEN SELECT id INTO found_id FROM tests WHERE id=NEW.target_id FOR KEY SHARE;
 WHEN 'USER_PLAN' THEN SELECT id INTO found_id FROM user_plans WHERE id=NEW.target_id FOR KEY SHARE;
 END CASE;
 IF found_id IS NULL THEN RAISE EXCEPTION 'Invalid target: % %',NEW.target_type,NEW.target_id USING ERRCODE='23503'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER tests_target_check BEFORE INSERT OR UPDATE OF target_type,target_id ON tests FOR EACH ROW EXECUTE FUNCTION validate_target();
CREATE TRIGGER reviews_target_check BEFORE INSERT OR UPDATE OF target_type,target_id ON user_review FOR EACH ROW EXECUTE FUNCTION validate_target();
CREATE FUNCTION restrict_target_delete() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF EXISTS(SELECT 1 FROM tests WHERE target_type=TG_ARGV[0] AND target_id=OLD.id) OR EXISTS(SELECT 1 FROM user_review WHERE target_type=TG_ARGV[0] AND target_id=OLD.id) THEN RAISE EXCEPTION 'Target is referenced' USING ERRCODE='23503'; END IF;
 RETURN OLD;
END $$;
CREATE TRIGGER direction_target_delete BEFORE DELETE ON directions FOR EACH ROW EXECUTE FUNCTION restrict_target_delete('DIRECTION');
CREATE TRIGGER chapter_target_delete BEFORE DELETE ON chapters FOR EACH ROW EXECUTE FUNCTION restrict_target_delete('CHAPTER');
CREATE TRIGGER topic_target_delete BEFORE DELETE ON topics FOR EACH ROW EXECUTE FUNCTION restrict_target_delete('TOPIC');
CREATE TRIGGER test_target_delete BEFORE DELETE ON tests FOR EACH ROW EXECUTE FUNCTION restrict_target_delete('TEST');
CREATE TRIGGER plan_target_delete BEFORE DELETE ON user_plans FOR EACH ROW EXECUTE FUNCTION restrict_target_delete('USER_PLAN');
