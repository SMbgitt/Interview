package ru.interview.trainer.review;

import java.util.List;

import ru.interview.trainer.auth.AccountService;
import ru.interview.trainer.catalog.CatalogService;
import ru.interview.trainer.learning.PlanService;
import org.springframework.jdbc.core.JdbcTemplate;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ReviewService {

    public enum CatalogTarget {
        DIRECTION("/catalog/directions/"), CHAPTER("/catalog/chapters/"), TOPIC("/catalog/topics/"),
        TEST("/assessment/tests/"), USER_PLAN("/plans/");

        private final String path;

        CatalogTarget(String path) {
            this.path = path;
        }

        public String path(long id) {
            return path + id;
        }
    }

    private final ReviewRepository reviews;
    private final AccountService accounts;
    private final CatalogService catalog;
    private final PlanService plans;
    private final JdbcTemplate jdbc;

    public ReviewService(ReviewRepository reviews, AccountService accounts, CatalogService catalog,
                         PlanService plans, JdbcTemplate jdbc) {
        this.reviews = reviews;
        this.accounts = accounts;
        this.catalog = catalog;
        this.plans = plans;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<Review> recent(CatalogTarget target, long id) {
        if (target == CatalogTarget.USER_PLAN) return List.of();
        return reviews.findTop20ByTargetTypeAndTargetIdOrderByCreatedAtDescIdDesc(target.name(), id);
    }

    @Transactional
    public void add(String username, CatalogTarget target, long id, String comment, int rate) {
        validate(comment, rate);
        long owner = accounts.accountId(username);
        checkTarget(owner, target, id);
        jdbc.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE",Long.class,owner);
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM user_review WHERE user_id=? AND target_type=? AND target_id=?)
                """,Boolean.class,owner,target.name(),id))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Отзыв уже опубликован. Его можно отредактировать");
        }
        int used = jdbc.queryForObject("""
                SELECT count(*) FROM review_publications WHERE user_id=? AND published_at >= now()-interval '1 hour'
                """,Integer.class,owner);
        if (used >= 10) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Лимит публикаций за час");
        jdbc.update("DELETE FROM review_publications WHERE user_id=? AND published_at < now()-interval '1 hour'",owner);
        reviews.saveAndFlush(new Review(owner, comment.strip(), rate, target.name(), id));
        jdbc.update("INSERT INTO review_publications(user_id) VALUES (?)",owner);
    }

    @Transactional(readOnly = true)
    public List<Review> own(String username, CatalogTarget target, long id) {
        long owner = accounts.accountId(username);
        checkTarget(owner, target, id);
        return reviews.findTop20ByTargetTypeAndTargetIdAndUserIdOrderByCreatedAtDescIdDesc(target.name(),id,owner);
    }

    @Transactional
    public void edit(String username, CatalogTarget target, long id, long review, String comment, int rate) {
        validate(comment, rate);
        owned(username,target,id,review).edit(comment.strip(),rate);
    }

    @Transactional
    public void delete(String username, CatalogTarget target, long id, long review) {
        reviews.delete(owned(username,target,id,review));
    }

    private Review owned(String username, CatalogTarget target, long id, long review) {
        long owner = accounts.accountId(username);
        checkTarget(owner,target,id);
        return reviews.findByIdAndUserIdAndTargetTypeAndTargetId(review,owner,target.name(),id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private void checkTarget(long owner, CatalogTarget target, long id) {
        switch (target) {
            case DIRECTION -> catalog.direction(id);
            case CHAPTER -> catalog.chapter(id);
            case TOPIC -> catalog.topic(id);
            case USER_PLAN -> plans.find(owner,id);
            case TEST -> {
                if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM tests WHERE id=?)",
                        Boolean.class,id))) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
        }
    }

    private static void validate(String comment, int rate) {
        if (rate < 1 || rate > 5 || comment.isBlank() || comment.length() > 2_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Проверьте текст отзыва и оценку");
        }
    }
}
