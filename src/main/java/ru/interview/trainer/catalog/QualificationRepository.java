package ru.interview.trainer.catalog;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

/** Reads qualification entries in the catalog. */
public interface QualificationRepository extends JpaRepository<Qualification, Long> {

    List<Qualification> findAllByOrderByRankAscNameAscIdAsc();
}
