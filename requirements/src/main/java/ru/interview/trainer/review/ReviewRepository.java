package ru.interview.trainer.review;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

/** Stores reviews and loads the most recent ones for a catalog entry. */
public interface ReviewRepository extends JpaRepository<Review, Long> {

    List<Review> findTop20ByTargetTypeAndTargetIdOrderByCreatedAtDescIdDesc(String targetType, Long targetId);
}
