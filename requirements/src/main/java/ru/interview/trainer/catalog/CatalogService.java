package ru.interview.trainer.catalog;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true)
public class CatalogService {

    private final QualificationRepository qualifications;
    private final DirectionRepository directions;
    private final ChapterRepository chapters;
    private final TopicRepository topics;
    private final MaterialRepository materials;

    public CatalogService(QualificationRepository qualifications, DirectionRepository directions,
                          ChapterRepository chapters, TopicRepository topics, MaterialRepository materials) {
        this.qualifications = qualifications;
        this.directions = directions;
        this.chapters = chapters;
        this.topics = topics;
        this.materials = materials;
    }

    public List<Qualification> qualifications() {
        return qualifications.findAllByOrderByRankAscNameAscIdAsc();
    }

    public List<Direction> directions(Long levelId) {
        if (levelId == null) {
            return directions.findAllByOrderByNameAscIdAsc();
        }
        qualification(levelId);
        return directions.findAllByLevelIdOrderByNameAscIdAsc(levelId);
    }

    public Qualification qualification(long id) {
        return qualifications.findById(id).orElseThrow(CatalogService::missing);
    }

    public Direction direction(long id) {
        return directions.findById(id).orElseThrow(CatalogService::missing);
    }

    public List<Chapter> chapters(long directionId) {
        return chapters.findAllByDirectionIdOrderBySortOrderAsc(directionId);
    }

    public Chapter chapter(long id) {
        return chapters.findById(id).orElseThrow(CatalogService::missing);
    }

    public List<Topic> topics(long chapterId) {
        return topics.findAllByChapterIdOrderBySortOrderAsc(chapterId);
    }

    public Topic topic(long id) {
        return topics.findById(id).orElseThrow(CatalogService::missing);
    }

    public List<Material> materials(long topicId) {
        return materials.findAllByTopicIdOrderByTitleAscIdAsc(topicId);
    }

    public Material material(long id) {
        return materials.findById(id).orElseThrow(CatalogService::missing);
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Запись каталога не найдена");
    }
}
