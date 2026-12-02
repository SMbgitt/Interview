package ru.interview.trainer.catalog;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

/** Reads topic entries in the catalog. */
public interface TopicRepository extends JpaRepository<Topic, Long> {

    List<Topic> findAllByChapterIdOrderBySortOrderAsc(Long chapterId);
}
