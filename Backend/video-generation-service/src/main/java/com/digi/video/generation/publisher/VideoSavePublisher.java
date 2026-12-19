package com.digi.video.generation.publisher;

import com.digi.video.generation.client.VideoSavingFeignClient.SaveVideoRequest;

public interface VideoSavePublisher {
    void publishVideoForSaving(SaveVideoRequest request);
}
