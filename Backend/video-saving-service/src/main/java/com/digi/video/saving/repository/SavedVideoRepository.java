package com.digi.video.saving.repository;

import com.digi.video.saving.entity.SavedVideo;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface SavedVideoRepository extends JpaRepository<SavedVideo, Long> {
    List<SavedVideo> findByUserId(Long userId);
}
