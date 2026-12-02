package ru.interview.trainer.catalog;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

/** Reads direction entries in the catalog. */
public interface DirectionRepository extends JpaRepository<Direction, Long> {

    List<Direction> findAllByOrderByNameAscIdAsc();
    List<Direction> findAllByLevelIdOrderByNameAscIdAsc(Long levelId);
}
