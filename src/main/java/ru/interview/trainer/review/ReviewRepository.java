package ru.interview.trainer.review;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

/** Stores reviews and loads the most recent ones for a catalog entry. */
public interface ReviewRepository extends JpaRepository<Review, Long> {

    List<Review> findTop20ByTargetTypeAndTargetIdOrderByCreatedAtDescIdDesc(String targetType, Long targetId);
    List<Review> findTop20ByTargetTypeAndTargetIdAndUserIdOrderByCreatedAtDescIdDesc(
            String targetType, Long targetId, Long userId);
    Optional<Review> findByIdAndUserIdAndTargetTypeAndTargetId(Long id, Long userId, String type, Long target);
}
