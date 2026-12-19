package com.digi.video.generation.client;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@FeignClient(name = "magichour-api", url = "${magichour.base-url}")
public interface MagicHourClient {

    // 1. Submit Text-to-Video Job
    @PostMapping("/v1/text-to-video")
    MagicHourCreateResponse createTextToVideo(
            @RequestHeader("Authorization") String bearerToken,
            @RequestBody MagicHourTextToVideoRequest request
    );

    // 2. Submit Image-to-Video Job (used to chain multi-minute segments seamlessly)
    @PostMapping("/v1/image-to-video")
    MagicHourCreateResponse createImageToVideo(
            @RequestHeader("Authorization") String bearerToken,
            @RequestBody MagicHourImageToVideoRequest request
    );

    // 3. Request Presigned Upload URL for extracted last frames
    @PostMapping("/v1/files/upload-urls")
    UploadUrlsResponse createUploadUrls(
            @RequestHeader("Authorization") String bearerToken,
            @RequestBody UploadUrlsRequest request
    );

    // 4. Poll Video Project Status & Download Link
    @GetMapping("/v1/video-projects/{id}")
    MagicHourProjectStatusResponse getProjectStatus(
            @RequestHeader("Authorization") String bearerToken,
            @PathVariable("id") String projectId
    );

    // 5. Check Remaining Credits & Plan on Magic Hour AI Account
    @GetMapping("/v1/account")
    Map<String, Object> getMagicHourAccountCredits(
            @RequestHeader("Authorization") String bearerToken
    );

    record MagicHourTextToVideoRequest(
            String name,
            @JsonProperty("end_seconds") Integer endSeconds,
            @JsonProperty("aspect_ratio") String aspectRatio,
            String resolution,
            String model,
            Boolean audio,
            Style style
    ) {
        public record Style(String prompt) {}
    }

    record MagicHourImageToVideoRequest(
            String name,
            @JsonProperty("end_seconds") Integer endSeconds,
            String resolution,
            String model,
            Boolean audio,
            Assets assets,
            Style style
    ) {
        public record Assets(@JsonProperty("image_file_path") String imageFilePath) {}
        public record Style(String prompt) {}
    }

    record UploadUrlsRequest(List<UploadItemRequest> items) {
        public record UploadItemRequest(String type, String extension) {}
    }

    record UploadUrlsResponse(List<UploadItemResponse> items) {
        public record UploadItemResponse(
                @JsonProperty("upload_url") String uploadUrl,
                @JsonProperty("file_path") String filePath
        ) {}
    }

    record MagicHourCreateResponse(
            String id,
            @JsonProperty("credits_charged") Integer creditsCharged
    ) {}

    record MagicHourProjectStatusResponse(
            String id,
            String status,
            @JsonProperty("credits_charged") Integer creditsCharged,
            List<DownloadItem> downloads
    ) {
        public record DownloadItem(String url, @JsonProperty("expires_at") String expiresAt) {}
    }
}
