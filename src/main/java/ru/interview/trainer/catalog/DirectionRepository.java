package ru.interview.trainer.catalog;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Reads direction entries in the catalog. */
public interface DirectionRepository extends JpaRepository<Direction, Long> {

    @Query("""
            select entry from Direction entry
            where entry.levelId = coalesce(:level, entry.levelId)
              and (
                  :term = '' or locate(lower(:term), lower(entry.name)) > 0
                  or locate(lower(:term), lower(coalesce(entry.description, ''))) > 0
              )
            order by entry.name, entry.id
            """)
    List<Direction> search(@Param("level") Long level, @Param("term") String term);
}
