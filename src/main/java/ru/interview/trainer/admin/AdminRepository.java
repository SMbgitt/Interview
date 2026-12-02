package ru.interview.trainer.admin;

import java.util.List;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;

@Repository
public class AdminRepository {

    private final EntityManager entities;

    public AdminRepository(EntityManager entities) {
        this.entities = entities;
    }

    List<?> list(AdminSection section, int offset, int limit) {
        // Entity types come exclusively from AdminSection.
        return entities.createQuery("select record from " + section.entity().getSimpleName()
                        + " record order by record.id desc", section.entity())
                .setFirstResult(offset)
                .setMaxResults(limit)
                .getResultList();
    }

    List<?> all(AdminSection section) {
        return list(section, 0, Integer.MAX_VALUE);
    }

    Object find(AdminSection section, long id) {
        return entities.find(section.entity(), id);
    }

    void save(Object entity, boolean isNew) {
        if (isNew) {
            entities.persist(entity);
        }
        entities.flush();
    }

    void delete(Object entity) {
        entities.remove(entity);
        entities.flush();
    }
}
