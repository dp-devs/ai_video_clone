package com.digi.video.generation.publisher;

import com.digi.video.generation.client.VideoSavingFeignClient;
import com.digi.video.generation.client.VideoSavingFeignClient.SaveVideoRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class RestVideoSavePublisher implements VideoSavePublisher {

    private final VideoSavingFeignClient videoSavingFeignClient;

    @Override
    public void publishVideoForSaving(SaveVideoRequest request) {
        log.info("Sending direct REST API call to Video Saving Service for job {}", request.generationJobId());
        videoSavingFeignClient.saveCompletedVideo(request);
    }
}
