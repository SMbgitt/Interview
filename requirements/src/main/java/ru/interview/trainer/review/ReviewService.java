package ru.interview.trainer.review;

import java.util.List;

import ru.interview.trainer.auth.AccountService;
import ru.interview.trainer.catalog.CatalogService;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ReviewService {

    public enum CatalogTarget {
        DIRECTION("directions"), CHAPTER("chapters"), TOPIC("topics");

        private final String path;

        CatalogTarget(String path) {
            this.path = path;
        }

        public String path(long id) {
            return "/catalog/" + path + "/" + id;
        }
    }

    private final ReviewRepository reviews;
    private final AccountService accounts;
    private final CatalogService catalog;

    public ReviewService(ReviewRepository reviews, AccountService accounts, CatalogService catalog) {
        this.reviews = reviews;
        this.accounts = accounts;
        this.catalog = catalog;
    }

    @Transactional(readOnly = true)
    public List<Review> recent(CatalogTarget target, long id) {
        return reviews.findTop20ByTargetTypeAndTargetIdOrderByCreatedAtDescIdDesc(target.name(), id);
    }

    @Transactional
    public void add(String username, CatalogTarget target, long id, String comment, int rate) {
        if (rate < 1 || rate > 5 || comment.isBlank() || comment.length() > 2_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Проверьте текст отзыва и оценку");
        }
        switch (target) {
            case DIRECTION -> catalog.direction(id);
            case CHAPTER -> catalog.chapter(id);
            case TOPIC -> catalog.topic(id);
        }
        reviews.saveAndFlush(new Review(accounts.accountId(username), comment.strip(), rate, target.name(), id));
    }
}
