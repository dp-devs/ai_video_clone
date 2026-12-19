package com.digi.video.saving.controller;

import com.digi.video.saving.entity.SavedVideo;
import com.digi.video.saving.repository.SavedVideoRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequiredArgsConstructor
public class VideoSavingController {

    private final SavedVideoRepository savedVideoRepository;

    @Value("${storage.local-dir}")
    private String localStorageDir;

    // 1. Internal API called synchronously by Video Generation Service
    @PostMapping("/internal/videos/save")
    public Map<String, Object> saveVideoFromUrl(@RequestBody SaveVideoRequest req) throws Exception {
        Path userFolder = Paths.get(localStorageDir, String.valueOf(req.userId()));
        Files.createDirectories(userFolder);

        String fileName = "video_" + req.externalProjectId() + ".mp4";
        Path targetPath = userFolder.resolve(fileName);

        String sourceUrl = req.downloadUrl();
        if (sourceUrl != null && sourceUrl.startsWith("file:")) {
            Path localMergedSource = Paths.get(URI.create(sourceUrl));
            log.info("Copying merged local video {} for job {}", localMergedSource, req.generationJobId());
            Files.copy(localMergedSource, targetPath, StandardCopyOption.REPLACE_EXISTING);
        } else {
            log.info("Downloading rendered video from Magic Hour URL for job {}", req.generationJobId());
            try (InputStream in = URI.create(sourceUrl).toURL().openStream()) {
                Files.copy(in, targetPath, StandardCopyOption.REPLACE_EXISTING);
            }
        }

        long fileSize = Files.size(targetPath);

        SavedVideo saved = SavedVideo.builder()
                .userId(req.userId())
                .generationJobId(req.generationJobId())
                .externalProjectId(req.externalProjectId())
                .title(req.title())
                .prompt(req.prompt())
                .durationSeconds(req.durationSeconds())
                .storagePath(targetPath.toAbsolutePath().toString())
                .fileSizeBytes(fileSize)
                .build();

        savedVideoRepository.save(saved);
        return Map.of("savedVideoId", saved.getId(), "storagePath", saved.getStoragePath(), "fileSizeBytes", fileSize);
    }

    // 2. User API: List all saved videos
    @GetMapping("/api/videos/saved")
    public List<SavedVideo> getMySavedVideos(@RequestHeader("X-User-Id") Long userId) {
        return savedVideoRepository.findByUserId(userId);
    }

    // 3. User API: Stream/Download saved MP4 file by SavedVideo ID
    @GetMapping("/api/videos/saved/{videoId}/download")
    public ResponseEntity<Resource> downloadVideo(
            @RequestHeader("X-User-Id") Long userId,
            @PathVariable Long videoId) {
        SavedVideo video = savedVideoRepository.findById(videoId)
                .filter(v -> v.getUserId().equals(userId))
                .orElseThrow(() -> new RuntimeException("Video not found or unauthorized"));

        FileSystemResource resource = new FileSystemResource(video.getStoragePath());
        return ResponseEntity.ok()
                .contentType(MediaType.valueOf("video/mp4"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + resource.getFilename() + "\"")
                .body(resource);
    }

    // 4. User API: Inline stream merged multi-segment MP4 file from shared storage
    @GetMapping("/api/videos/saved/stream-file/{fileName:.+}")
    public ResponseEntity<Resource> streamMergedFile(@PathVariable String fileName) {
        Path baseDir = Paths.get(localStorageDir).toAbsolutePath().normalize();
        Path filePath = baseDir.resolve(fileName).normalize();

        if (!filePath.startsWith(baseDir) || !Files.exists(filePath)) {
            return ResponseEntity.notFound().build();
        }

        FileSystemResource resource = new FileSystemResource(filePath);
        return ResponseEntity.ok()
                .contentType(MediaType.valueOf("video/mp4"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + filePath.getFileName() + "\"")
                .body(resource);
    }

    public record SaveVideoRequest(
            Long userId,
            Long generationJobId,
            String externalProjectId,
            String title,
            String prompt,
            Integer durationSeconds,
            String downloadUrl
    ) {}
}