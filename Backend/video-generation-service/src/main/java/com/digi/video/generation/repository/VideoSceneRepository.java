package com.digi.video.generation.repository;

import com.digi.video.generation.entity.VideoScene;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface VideoSceneRepository extends JpaRepository<VideoScene, Long> {
    List<VideoScene> findByJobIdOrderBySceneIndexAsc(Long jobId);
    Optional<VideoScene> findByJobIdAndSceneIndex(Long jobId, Integer sceneIndex);
}
