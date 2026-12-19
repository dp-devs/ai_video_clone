package com.digi.video.generation.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import java.util.Map;

@FeignClient(name = "video-saving-service", url = "${services.video-saving-service-url}")
public interface VideoSavingFeignClient {
    @PostMapping("/internal/videos/save")
    Map<String, Object> saveCompletedVideo(@RequestBody SaveVideoRequest payload);

    record SaveVideoRequest(
            Long userId,
            Long generationJobId,
            String externalProjectId,
            String title,
            String prompt,
            Integer durationSeconds,
            String downloadUrl
    ) {}
}
