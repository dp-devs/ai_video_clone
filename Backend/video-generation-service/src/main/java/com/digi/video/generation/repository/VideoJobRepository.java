package com.digi.video.generation.repository;

import com.digi.video.generation.entity.VideoGenerationJob;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface VideoJobRepository extends JpaRepository<VideoGenerationJob, Long> {
    List<VideoGenerationJob> findByStatusIn(List<String> statuses);
    List<VideoGenerationJob> findByUserId(Long userId);
}
