package ru.interview.trainer.catalog;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

/** Reads chapter entries in the catalog. */
public interface ChapterRepository extends JpaRepository<Chapter, Long> {

    List<Chapter> findAllByDirectionIdOrderBySortOrderAsc(Long directionId);
}
