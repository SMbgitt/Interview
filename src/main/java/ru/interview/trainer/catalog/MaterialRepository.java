package ru.interview.trainer.catalog;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

/** Reads material entries in the catalog. */
public interface MaterialRepository extends JpaRepository<Material, Long> {

    List<Material> findAllByTopicIdOrderByTitleAscIdAsc(Long topicId);
}
