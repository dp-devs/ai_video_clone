package com.digi.video.generation.controller;

import com.digi.video.generation.entity.VideoGenerationJob;
import com.digi.video.generation.entity.VideoScene;
import com.digi.video.generation.repository.VideoJobRepository;
import com.digi.video.generation.service.MagicHourKeyManager;
import com.digi.video.generation.service.VideoGenerationService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequiredArgsConstructor
public class VideoGenerationController {

    private final VideoGenerationService generationService;
    private final VideoJobRepository jobRepository;
    private final MagicHourKeyManager keyManager;

    @PostMapping("/api/videos/generate")
    public VideoGenerationJob generateVideo(
            @RequestHeader("X-User-Id") Long userId,
            @RequestBody GenerateVideoDto dto) {
        if (dto.getModel() == null || dto.getModel().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Field 'model' is required.");
        }
        int seconds = dto.resolvedSeconds();
        return generationService.submitTextToVideo(
                userId,
                dto.getName() != null ? dto.getName() : "AI Video Clip",
                dto.getPrompt(),
                seconds,
                dto.getAspectRatio() != null ? dto.getAspectRatio() : "16:9",
                dto.getResolution() != null ? dto.getResolution() : "480p",
                dto.getModel().trim(),
                dto.getAudio() != null ? dto.getAudio() : true,
                dto.getScenes(),
                dto.getStartImage()
        );
    }

    @GetMapping("/api/videos/generate/estimate")
    public Map<String, Object> estimateCredits(
            @RequestParam(defaultValue = "60") Integer seconds,
            @RequestParam(defaultValue = "480p") String resolution,
            @RequestParam(defaultValue = "true") Boolean audio,
            @RequestParam String model,
            @RequestParam(required = false) Integer sceneCount) {
        if (model == null || model.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Query parameter 'model' is required.");
        }

        String effectiveModel = model.trim();
        boolean effectiveAudio = Boolean.TRUE.equals(audio) && !effectiveModel.toLowerCase().contains("wan-2");

        int cost = VideoGenerationService.calculateCredits(seconds, resolution, effectiveAudio, effectiveModel);
        return Map.of(
                "durationSeconds", seconds,
                "resolution", resolution,
                "model", effectiveModel,
                "audio", effectiveAudio,
                "estimatedCredits", cost
        );
    }

    @GetMapping("/api/videos/generate/my-jobs")
    public List<VideoGenerationJob> getMyJobs(@RequestHeader("X-User-Id") Long userId) {
        return jobRepository.findByUserId(userId);
    }

    // Scene-by-scene live progress for a video generation job
    @GetMapping("/api/videos/generate/jobs/{jobId}/scenes")
    public List<VideoScene> getJobScenes(
            @RequestHeader("X-User-Id") Long userId,
            @PathVariable Long jobId) {
        return generationService.getJobScenes(userId, jobId);
    }

    // Resume a failed multi-scene job from the first unfinished scene without regenerating completed clips
    @PostMapping("/api/videos/generate/jobs/{jobId}/resume")
    public VideoGenerationJob resumeJob(
            @RequestHeader("X-User-Id") Long userId,
            @PathVariable Long jobId) {
        return generationService.resumeFailedJob(userId, jobId);
    }

    // Check remaining credits directly from Magic Hour AI
    @GetMapping("/api/admin/magichour/credits")
    public Map<String, Object> checkMagicHourCredits() {
        return generationService.getMagicHourRemainingCredits();
    }

    // Check masked active key status
    @GetMapping("/api/admin/magichour/key-status")
    public Map<String, Object> getKeyStatus() {
        return Map.of("maskedActiveKey", keyManager.getMaskedActiveKey());
    }

    // Admin: Fetch all configured Magic Hour keys from server (for editing / bulk delete / deploy)
    @GetMapping("/api/admin/magichour/keys")
    public Map<String, Object> getServerKeys() {
        List<String> keys = keyManager.getAllConfiguredKeys();
        List<Object> items = new ArrayList<>();
        for (int i = 0; i < keys.size(); i++) {
            String raw = keys.get(i);
            items.add(Map.of(
                    "index", i,
                    "key", raw,
                    "masked", MagicHourKeyManager.mask(raw)
            ));
        }
        return Map.of(
                "count", keys.size(),
                "keys", items
        );
    }

    // Admin: Deploy updated key list to memory + /app/config/ai-video.env
    @PostMapping("/api/admin/magichour/keys/deploy")
    public Map<String, Object> deployMagicHourKeys(@RequestBody(required = false) RotateKeyDto dto) {
        List<String> keysToDeploy = (dto != null && dto.getKeys() != null) ? dto.getKeys() : List.of();
        boolean persistedToDisk = keyManager.deployKeys(keysToDeploy);
        return Map.of(
                "status", "DEPLOYED",
                "persistedToDisk", persistedToDisk,
                "keyCount", keyManager.getAllConfiguredKeys().size(),
                "maskedActiveKey", keyManager.getMaskedActiveKey()
        );
    }

    // Admin: Platform Video Generation Analytics
    @GetMapping("/api/admin/magichour/analytics")
    public Map<String, Object> getAdminAnalytics() {
        List<VideoGenerationJob> allJobs = jobRepository.findAll();

        long totalJobs = allJobs.size();
        long completedJobs = allJobs.stream().filter(j -> "COMPLETE".equalsIgnoreCase(j.getStatus())).count();
        long failedJobs = allJobs.stream().filter(j -> "FAILED".equalsIgnoreCase(j.getStatus())).count();
        long activeJobs = allJobs.stream().filter(j ->
                "QUEUED".equalsIgnoreCase(j.getStatus()) || "RENDERING".equalsIgnoreCase(j.getStatus())
        ).count();

        long totalDurationSeconds = allJobs.stream()
                .filter(j -> "COMPLETE".equalsIgnoreCase(j.getStatus()) && j.getDurationSeconds() != null)
                .mapToLong(VideoGenerationJob::getDurationSeconds)
                .sum();

        long totalCreditsCharged = allJobs.stream()
                .filter(j -> !"FAILED".equalsIgnoreCase(j.getStatus()) && j.getCreditsCharged() != null)
                .mapToLong(VideoGenerationJob::getCreditsCharged)
                .sum();

        Map<String, Long> byModel = allJobs.stream()
                .collect(Collectors.groupingBy(
                        j -> j.getModel() != null ? j.getModel() : "unknown",
                        Collectors.counting()
                ));

        Map<String, Long> byResolution = allJobs.stream()
                .collect(Collectors.groupingBy(
                        j -> j.getResolution() != null ? j.getResolution() : "480p",
                        Collectors.counting()
                ));

        var recentJobs = allJobs.stream()
                .sorted(Comparator.comparing(VideoGenerationJob::getId).reversed())
                .limit(10)
                .map(j -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", j.getId());
                    m.put("userId", j.getUserId());
                    m.put("name", j.getName());
                    m.put("model", j.getModel());
                    m.put("resolution", j.getResolution());
                    m.put("durationSeconds", j.getDurationSeconds());
                    m.put("creditsCharged", j.getCreditsCharged());
                    m.put("status", j.getStatus());
                    m.put("createdAt", j.getCreatedAt() != null ? j.getCreatedAt().toString() : null);
                    return m;
                })
                .toList();

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("totalJobs", totalJobs);
        res.put("completedJobs", completedJobs);
        res.put("activeJobs", activeJobs);
        res.put("failedJobs", failedJobs);
        res.put("successRate", totalJobs > 0 ? Math.round((completedJobs * 100.0) / totalJobs) : 0);
        res.put("totalDurationSeconds", totalDurationSeconds);
        res.put("totalCreditsCharged", totalCreditsCharged);
        res.put("byModel", byModel);
        res.put("byResolution", byResolution);
        res.put("recentJobs", recentJobs);
        return res;
    }

    // Existing hot-reload endpoint (kept 100% backward compatible)
    @PostMapping("/api/admin/magichour/rotate-key")
    public Map<String, Object> rotateMagicHourKey(@RequestBody(required = false) RotateKeyDto dto) {
        if (dto != null && dto.getKeys() != null && !dto.getKeys().isEmpty()) {
            keyManager.deployKeys(dto.getKeys());
        } else {
            keyManager.reloadFromFile();
        }
        return Map.of(
                "status", "ROTATED",
                "keyCount", keyManager.getAllConfiguredKeys().size(),
                "maskedActiveKey", keyManager.getMaskedActiveKey()
        );
    }

    @Data
    public static class RotateKeyDto {
        private List<String> keys;
    }

    @Data
    public static class SceneInputDto {
        private Integer sceneNumber;
        private Integer durationSeconds;
        private String actionSummary;
        private String magicHourPrompt;
        private Boolean freshAnchor;
    }

    @Data
    public static class GenerateVideoDto {
        private String name;
        private String prompt;
        private Integer targetDurationSeconds;
        private Integer endSeconds;
        private Integer durationMinutes;
        private String aspectRatio;
        private String resolution;
        private String model;
        private Boolean audio;
        private List<SceneInputDto> scenes;
        private String startImage; // Optional base64 data URL for Scene 1 I2V

        public int resolvedSeconds() {
            if (targetDurationSeconds != null && targetDurationSeconds > 0) {
                return targetDurationSeconds;
            }
            if (endSeconds != null && endSeconds > 0) {
                return endSeconds;
            }
            if (durationMinutes != null && durationMinutes > 0) {
                return durationMinutes * 60;
            }
            if (scenes != null && !scenes.isEmpty()) {
                return scenes.size() * 5;
            }
            return 5;
        }
    }
}
