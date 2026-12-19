package com.digi.video.generation.service;

import com.digi.video.generation.client.MagicHourClient;
import com.digi.video.generation.client.MagicHourClient.*;
import com.digi.video.generation.client.UserCreditClient;
import com.digi.video.generation.client.VideoSavingFeignClient.SaveVideoRequest;
import com.digi.video.generation.controller.VideoGenerationController.SceneInputDto;
import com.digi.video.generation.entity.VideoGenerationJob;
import com.digi.video.generation.entity.VideoScene;
import com.digi.video.generation.publisher.VideoSavePublisher;
import com.digi.video.generation.repository.VideoJobRepository;
import com.digi.video.generation.repository.VideoSceneRepository;
import com.digi.video.generation.util.VideoStitcherUtil;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Base64;

@Slf4j
@Service
@RequiredArgsConstructor
public class VideoGenerationService {

    private static final int MAX_SCENE_SECONDS = 5;
    private static final int MAX_SINGLE_CLIP_SECONDS = 10;
    private static final int MAX_CONSECUTIVE_I2V_CHAIN = 20;
    private static final int MAX_SCENE_RETRIES = 2;
    private static final String SHARED_SAVED_DIR = "/app/saved-videos";
    private static final String SHARED_CHAIN_DIR = "/app/saved-videos/chains";
    private static final Pattern SCENE_MARKER_PATTERN = Pattern.compile("(?im)^\\s*Scene\\s+(\\d+)\\s*:\\s*");

    private final MagicHourClient magicHourClient;
    private final MagicHourKeyManager keyManager;
    private final UserCreditClient userCreditClient;
    private final VideoSavePublisher videoSavePublisher;
    private final VideoJobRepository jobRepository;
    private final VideoSceneRepository sceneRepository;
    private final VideoStitcherUtil videoStitcherUtil;

    /**
     - Model-aware Magic Hour credit estimator:
     - - minimax-h3: 18 base/sec + 6 audio/sec (10s 480p + audio = 240 credits)
     - - wan-2.2:    15 base/sec, no audio     (10s 480p         = 150 credits)
     - - wan-3.0:    18 base/sec, native audio included
     - - seedance:   16 base/sec, native audio included
     - - ltx-2.5:    12 base/sec + 4 audio/sec (10s 480p + audio = 160 credits)
     */
    public static int calculateCredits(int durationSeconds, String resolution, boolean audio, String model) {
        double resMultiplier = switch (resolution == null ? "480p" : resolution.toLowerCase()) {
            case "720p" -> 1.5;
            case "1080p" -> 2.0;
            default -> 1.0;
        };

        String normalizedModel = model == null ? "ltx-2.5" : model.toLowerCase();
        int baseRatePerSec;
        int audioRatePerSec;

        if (normalizedModel.contains("minimax")) {
            baseRatePerSec = 18;
            audioRatePerSec = 6;
        } else if (normalizedModel.contains("wan-2")) {
            baseRatePerSec = 15;
            audioRatePerSec = 0;
        } else if (normalizedModel.contains("wan-3")) {
            baseRatePerSec = 18;
            audioRatePerSec = 0;
        } else if (normalizedModel.contains("seedance")) {
            baseRatePerSec = 16;
            audioRatePerSec = 0;
        } else {
            // ltx-2.5 / ltx-2 default
            baseRatePerSec = 12;
            audioRatePerSec = 4;
        }

        int base = (int) Math.ceil(durationSeconds * baseRatePerSec * resMultiplier);
        int audioCost = (audio && audioRatePerSec > 0) ? (durationSeconds * audioRatePerSec) : 0;
        return base + audioCost;
    }

    private String selectBestKeyForSegment(int segmentCreditsNeeded) {
        List<String> keys = keyManager.getAllConfiguredKeys();
        if (keys.size() <= 1) {
            return keyManager.getCurrentKey();
        }

        String bestKey = null;
        int highestCredits = -1;

        for (String key : keys) {
            try {
                Map<String, Object> account = magicHourClient.getMagicHourAccountCredits("Bearer " + key);
                int available = extractNumericCredits(account);
                log.info("Magic Hour key {} has {} credits available (segment needs ~{})",
                        MagicHourKeyManager.mask(key), available, segmentCreditsNeeded);

                if (available >= segmentCreditsNeeded) {
                    return key;
                }
                if (available > highestCredits) {
                    highestCredits = available;
                    bestKey = key;
                }
            } catch (Exception e) {
                log.warn("Could not query balance for key {}: {}", MagicHourKeyManager.mask(key), e.getMessage());
            }
        }
        return bestKey != null ? bestKey : keyManager.getNextKeyRoundRobin();
    }

    private int extractNumericCredits(Map<String, Object> account) {
        if (account == null) return 0;
        for (String field : List.of("credits", "remaining_credits", "balance", "available_credits")) {
            Object val = account.get(field);
            if (val instanceof Number num) {
                return num.intValue();
            }
        }
        return 0;
    }

    private Integer fetchAvailableCreditsOrNull(String key) {
        try {
            Map<String, Object> acc = magicHourClient.getMagicHourAccountCredits("Bearer " + key);
            return extractNumericCredits(acc);
        } catch (Exception e) {
            log.debug("Could not fetch balance for key {}: {}", MagicHourKeyManager.mask(key), e.getMessage());
            return null;
        }
    }

    private int getAvailableCreditsForKey(String key) {
        Integer credits = fetchAvailableCreditsOrNull(key);
        return credits != null ? credits : 0;
    }

    private record SubmissionResult(
            MagicHourCreateResponse response,
            String usedApiKey,
            Integer creditsBefore,
            Integer creditsAfter,
            Integer actualCreditsDeducted
    ) {}

    private record ResolvedSceneSpec(
            int sceneNumber,
            int durationSeconds,
            String prompt,
            String actionSummary,
            boolean freshAnchor
    ) {}

    private record SavedImageFile(Path path, String ext, String contentType) {}

    private SubmissionResult submitWithKeyPool(
            int segmentCreditsNeeded,
            BiFunction<String, String, MagicHourCreateResponse> submitCall) {
        String primaryChoice = selectBestKeyForSegment(segmentCreditsNeeded);
        List<String> attemptOrder = new ArrayList<>();
        attemptOrder.add(primaryChoice);
        attemptOrder.addAll(keyManager.getAlternateKeysInOrder(primaryChoice));

        FeignException lastFeignError = null;
        for (int i = 0; i < attemptOrder.size(); i++) {
            String candidateKey = attemptOrder.get(i);
            try {
                Integer creditsBefore = fetchAvailableCreditsOrNull(candidateKey);
                MagicHourCreateResponse resp = submitCall.apply("Bearer " + candidateKey, candidateKey);
                Integer creditsAfter = fetchAvailableCreditsOrNull(candidateKey);
                Integer actualDeducted = (creditsBefore != null && creditsAfter != null && creditsBefore >= creditsAfter)
                        ? (creditsBefore - creditsAfter)
                        : null;
                return new SubmissionResult(resp, candidateKey, creditsBefore, creditsAfter, actualDeducted);
            } catch (FeignException ex) {
                int status = ex.status();
                if (status == 401 || status == 402 || status == 403 || status == 429 || status == 400) {
                    lastFeignError = ex;
                    if (i + 1 < attemptOrder.size()) {
                        log.warn("Key {} returned HTTP {}; rotating to next key {} ({}/{})",
                                MagicHourKeyManager.mask(candidateKey), status,
                                MagicHourKeyManager.mask(attemptOrder.get(i + 1)),
                                i + 2, attemptOrder.size());
                    }
                    continue;
                }
                throw ex;
            }
        }
        throw lastFeignError != null ? lastFeignError : new IllegalStateException("All Magic Hour API keys failed.");
    }

    private void logMagicHourCreditTrace(
            Long jobId, int sceneNumber, int totalScenes, String mode,
            String model, String resolution, int durationSeconds, boolean audio,
            int estimatedCredits, SubmissionResult result) {
        log.info("MAGIC_HOUR_CREDITS_TRACE job={} scene={}/{} mode={} model={} res={} dur={}s audio={} key={} before={} after={} actualDeducted={} estimated={}",
                jobId, sceneNumber, totalScenes, mode, model, resolution, durationSeconds, audio,
                MagicHourKeyManager.mask(result.usedApiKey()),
                result.creditsBefore(), result.creditsAfter(), result.actualCreditsDeducted(), estimatedCredits);
    }

    public VideoGenerationJob submitTextToVideo(
            Long userId,
            String name,
            String prompt,
            Integer seconds,
            String aspectRatio,
            String resolution,
            String model,
            Boolean audio) {
        return submitTextToVideo(userId, name, prompt, seconds, aspectRatio, resolution, model, audio, (List<SceneInputDto>) null, null);
    }

    public VideoGenerationJob submitTextToVideo(
            Long userId,
            String name,
            String prompt,
            Integer seconds,
            String aspectRatio,
            String resolution,
            String model,
            Boolean audio,
            int estimatedCost) {
        return submitMultiSceneJob(userId, name, prompt, seconds, aspectRatio, resolution, model, audio, null, estimatedCost, null);
    }

    public VideoGenerationJob submitTextToVideo(
            Long userId,
            String name,
            String prompt,
            Integer seconds,
            String aspectRatio,
            String resolution,
            String model,
            Boolean audio,
            List<SceneInputDto> scenes) {
        return submitMultiSceneJob(userId, name, prompt, seconds, aspectRatio, resolution, model, audio, scenes, null, null);
    }

    public VideoGenerationJob submitTextToVideo(
            Long userId,
            String name,
            String prompt,
            Integer seconds,
            String aspectRatio,
            String resolution,
            String model,
            Boolean audio,
            List<SceneInputDto> scenes,
            String startImage) {
        return submitMultiSceneJob(userId, name, prompt, seconds, aspectRatio, resolution, model, audio, scenes, null, startImage);
    }

    private VideoGenerationJob submitMultiSceneJob(
            Long userId,
            String name,
            String prompt,
            Integer seconds,
            String aspectRatio,
            String resolution,
            String model,
            Boolean audio,
            List<SceneInputDto> incomingScenes,
            Integer explicitEstimatedCost,
            String startImage) {

        int requestedSeconds = (seconds != null && seconds > 0) ? seconds : 5;
        if (requestedSeconds > 300) {
            throw new IllegalArgumentException("Maximum supported video duration is 5 minutes (300 seconds).");
        }

        List<ResolvedSceneSpec> resolvedScenes = resolveScenes(prompt, requestedSeconds, incomingScenes);
        if (resolvedScenes.isEmpty()) {
            throw new IllegalArgumentException("At least one scene or prompt is required to generate a video.");
        }

        int totalSeconds = resolvedScenes.stream().mapToInt(ResolvedSceneSpec::durationSeconds).sum();
        if (totalSeconds > 300) {
            throw new IllegalArgumentException("Maximum supported video duration is 5 minutes (300 seconds).");
        }

        int totalSegments = resolvedScenes.size();
        String resolvedResolution = resolution != null ? resolution : "480p";
        String resolvedAspectRatio = (aspectRatio != null && !aspectRatio.isBlank()) ? aspectRatio : "16:9";
        boolean isMultiScene = totalSegments > 1 || totalSeconds > MAX_SINGLE_CLIP_SECONDS;
        String effectiveModel = (model != null && !model.isBlank())
                ? model.trim()
                : (isMultiScene ? "minimax-h3" : "ltx-2.5");
        boolean includeAudio = Boolean.TRUE.equals(audio) && !effectiveModel.toLowerCase().contains("wan-2");

        int estimatedCost = explicitEstimatedCost != null
                ? explicitEstimatedCost
                : calculateCredits(totalSeconds, resolvedResolution, includeAudio, effectiveModel);

        String combinedPromptForRecord = (prompt != null && !prompt.isBlank())
                ? prompt
                : buildCombinedPromptSummary(resolvedScenes);

        boolean hasStartImage = startImage != null && !startImage.isBlank();

        userCreditClient.deductCredits(userId, estimatedCost);

        try {
            String workDirStr = null;
            Path workDir = null;
            if (totalSegments > 1 || hasStartImage) {
                Path chainRoot = Paths.get(SHARED_CHAIN_DIR);
                Files.createDirectories(chainRoot);
                workDir = Files.createTempDirectory(chainRoot, "ai_vid_chain_");
                workDirStr = workDir.toAbsolutePath().toString();
            }

            SavedImageFile savedStartImage = (hasStartImage && workDir != null)
                    ? saveDataUrlToFile(startImage, workDir, "start_frame")
                    : null;

            ResolvedSceneSpec firstScene = resolvedScenes.get(0);
            int firstSegmentCost = calculateCredits(firstScene.durationSeconds(), resolvedResolution, includeAudio, effectiveModel);
            String firstClipName = totalSegments == 1 ? name : name + "-scene-1";

            SubmissionResult result;
            boolean usedStartI2v = savedStartImage != null;

            if (usedStartI2v) {
                final SavedImageFile imgFile = savedStartImage;
                result = submitWithKeyPool(firstSegmentCost, (bearer, rawKey) -> {
                    try {
                        String uploadedImagePath = uploadImageToMagicHour(
                                imgFile.path(), imgFile.ext(), imgFile.contentType(), bearer);
                        MagicHourImageToVideoRequest i2vReq = new MagicHourImageToVideoRequest(
                                firstClipName,
                                firstScene.durationSeconds(),
                                resolvedResolution,
                                effectiveModel,
                                includeAudio,
                                new MagicHourImageToVideoRequest.Assets(uploadedImagePath),
                                new MagicHourImageToVideoRequest.Style(firstScene.prompt())
                        );
                        return magicHourClient.createImageToVideo(bearer, i2vReq);
                    } catch (Exception e) {
                        if (e instanceof RuntimeException re) throw re;
                        throw new RuntimeException(e);
                    }
                });
            } else {
                MagicHourTextToVideoRequest request = new MagicHourTextToVideoRequest(
                        firstClipName,
                        firstScene.durationSeconds(),
                        resolvedAspectRatio,
                        resolvedResolution,
                        effectiveModel,
                        includeAudio,
                        new MagicHourTextToVideoRequest.Style(firstScene.prompt())
                );
                result = submitWithKeyPool(
                        firstSegmentCost,
                        (bearer, rawKey) -> magicHourClient.createTextToVideo(bearer, request)
                );
            }

            VideoGenerationJob job = VideoGenerationJob.builder()
                    .userId(userId)
                    .externalProjectId(result.response().id())
                    .activeApiKey(result.usedApiKey())
                    .name(name)
                    .prompt(combinedPromptForRecord)
                    .model(effectiveModel)
                    .resolution(resolvedResolution)
                    .aspectRatio(resolvedAspectRatio)
                    .audio(includeAudio)
                    .durationSeconds(totalSeconds)
                    .totalSegments(totalSegments)
                    .completedSegments(0)
                    .consecutiveI2vCount(usedStartI2v ? 1 : 0)
                    .currentSceneSummary("Scene 1/" + totalSegments
                            + (usedStartI2v ? " [I2V Start]: " : ": ") + firstScene.actionSummary())
                    .workDirPath(workDirStr)
                    .creditsCharged(estimatedCost)
                    .status("QUEUED")
                    .build();

            VideoGenerationJob savedJob = jobRepository.save(job);

            List<VideoScene> sceneEntities = new ArrayList<>(totalSegments);
            for (int i = 0; i < totalSegments; i++) {
                ResolvedSceneSpec spec = resolvedScenes.get(i);
                VideoScene entity = VideoScene.builder()
                        .jobId(savedJob.getId())
                        .sceneIndex(i)
                        .sceneNumber(spec.sceneNumber())
                        .durationSeconds(spec.durationSeconds())
                        .prompt(spec.prompt())
                        .actionSummary(spec.actionSummary())
                        .freshAnchor(i == 0 || spec.freshAnchor())
                        .externalProjectId(i == 0 ? result.response().id() : null)
                        .apiKeyUsed(i == 0 ? result.usedApiKey() : null)
                        .status(i == 0 ? "QUEUED" : "PENDING")
                        .retryCount(0)
                        .build();
                sceneEntities.add(entity);
            }
            sceneRepository.saveAll(sceneEntities);

            logMagicHourCreditTrace(
                    savedJob.getId(), 1, totalSegments, usedStartI2v ? "I2V-START" : "T2V",
                    effectiveModel, resolvedResolution, firstScene.durationSeconds(), includeAudio,
                    firstSegmentCost, result
            );

            log.info("Started job {} ({} scenes, {}s total, model={}, resolution={}, scene1Mode={}). Scene 1 submitted as project {}",
                    savedJob.getId(), totalSegments, totalSeconds, effectiveModel, resolvedResolution,
                    usedStartI2v ? "I2V-START" : "T2V", result.response().id());

            return savedJob;
        } catch (Exception e) {
            userCreditClient.refundCredits(userId, estimatedCost);
            throw new RuntimeException("Failed to start video generation: " + e.getMessage(), e);
        }
    }

    private List<ResolvedSceneSpec> resolveScenes(String prompt, int requestedSeconds, List<SceneInputDto> incomingScenes) {
        List<ResolvedSceneSpec> result = new ArrayList<>();

        // 1. Explicit per-scene storyboard list from frontend
        if (incomingScenes != null && !incomingScenes.isEmpty()) {
            boolean multi = incomingScenes.size() > 1;
            int idx = 1;
            for (SceneInputDto s : incomingScenes) {
                if (idx > 60) break;
                String scenePrompt = (s.getMagicHourPrompt() != null && !s.getMagicHourPrompt().isBlank())
                        ? s.getMagicHourPrompt().trim()
                        : (prompt != null ? prompt.trim() : "");
                if (scenePrompt.isBlank()) continue;

                int rawDur = (s.getDurationSeconds() != null && s.getDurationSeconds() > 0)
                        ? s.getDurationSeconds()
                        : MAX_SCENE_SECONDS;
                int dur = multi
                        ? MAX_SCENE_SECONDS
                        : Math.max(5, Math.min(MAX_SINGLE_CLIP_SECONDS, rawDur));
                String summary = (s.getActionSummary() != null && !s.getActionSummary().isBlank())
                        ? s.getActionSummary().trim()
                        : "Scene " + idx;
                boolean anchor = (idx == 1) || Boolean.TRUE.equals(s.getFreshAnchor());
                result.add(new ResolvedSceneSpec(idx, dur, scenePrompt, summary, anchor));
                idx++;
            }
            if (!result.isEmpty()) {
                return result;
            }
        }

        String safePrompt = prompt != null ? prompt.trim() : "";
        if (safePrompt.isBlank()) {
            return result;
        }

        // 2. Auto-detect merged storyboard prompt ("Scene 1: ... Scene 2: ...") for instant backward compatibility
        List<String> splitPrompts = splitMergedScenePrompt(safePrompt);
        if (splitPrompts.size() >= 2) {
            int limit = Math.min(60, splitPrompts.size());
            for (int i = 0; i < limit; i++) {
                int num = i + 1;
                result.add(new ResolvedSceneSpec(
                        num,
                        MAX_SCENE_SECONDS,
                        splitPrompts.get(i),
                        "Scene " + num,
                        i == 0
                ));
            }
            log.info("Auto-split merged storyboard prompt into {} independent 5-second scenes", result.size());
            return result;
        }

        // 3. Standalone short clip (<= 10s) — keep as 1 single clip
        if (requestedSeconds <= MAX_SINGLE_CLIP_SECONDS) {
            result.add(new ResolvedSceneSpec(1, requestedSeconds, safePrompt, "Single clip", true));
            return result;
        }

        // 4. Plain long prompt (> 10s up to 5 min) — split into strict 5-second scenes to avoid 10s drift
        int totalScenes = Math.min(60, (int) Math.ceil((double) requestedSeconds / MAX_SCENE_SECONDS));
        int remaining = requestedSeconds;
        for (int i = 0; i < totalScenes; i++) {
            int num = i + 1;
            int segDur = Math.min(MAX_SCENE_SECONDS, remaining);
            remaining -= segDur;
            String segPrompt = (i == 0)
                    ? safePrompt + " (opening beat, 5-second continuous shot)"
                    : safePrompt + " (seamless visual continuation, beat " + num + " of " + totalScenes + ", do not repeat earlier dialogue)";
            result.add(new ResolvedSceneSpec(num, Math.max(2, segDur), segPrompt, "Part " + num + " of " + totalScenes, i == 0));
        }
        return result;
    }

    private List<String> splitMergedScenePrompt(String prompt) {
        Matcher matcher = SCENE_MARKER_PATTERN.matcher(prompt);
        List<int[]> spans = new ArrayList<>();
        while (matcher.find()) {
            spans.add(new int[]{matcher.start(), matcher.end()});
        }
        if (spans.size() < 2) {
            return List.of();
        }
        List<String> scenes = new ArrayList<>(spans.size());
        for (int i = 0; i < spans.size(); i++) {
            int contentStart = spans.get(i)[1];
            int contentEnd = (i + 1 < spans.size()) ? spans.get(i + 1)[0] : prompt.length();
            String part = prompt.substring(contentStart, contentEnd).trim();
            if (!part.isBlank()) {
                scenes.add(part);
            }
        }
        return scenes;
    }

    private String buildCombinedPromptSummary(List<ResolvedSceneSpec> scenes) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < scenes.size(); i++) {
            if (i > 0) sb.append("\n\n");
            sb.append("Scene ").append(scenes.get(i).sceneNumber()).append(": ").append(scenes.get(i).prompt());
        }
        return sb.toString();
    }

    public List<VideoScene> getJobScenes(Long userId, Long jobId) {
        VideoGenerationJob job = jobRepository.findById(jobId)
                .orElseThrow(() -> new IllegalArgumentException("Video job not found: " + jobId));
        if (!userId.equals(job.getUserId())) {
            throw new SecurityException("Not authorized to view scenes for job " + jobId);
        }
        return sceneRepository.findByJobIdOrderBySceneIndexAsc(jobId);
    }

    public VideoGenerationJob resumeFailedJob(Long userId, Long jobId) {
        VideoGenerationJob job = jobRepository.findById(jobId)
                .orElseThrow(() -> new IllegalArgumentException("Video job not found: " + jobId));
        if (!userId.equals(job.getUserId())) {
            throw new SecurityException("Not authorized to resume job " + jobId);
        }
        if (!"FAILED".equalsIgnoreCase(job.getStatus())) {
            throw new IllegalArgumentException("Only FAILED jobs can be resumed. Current status: " + job.getStatus());
        }

        List<VideoScene> scenes = sceneRepository.findByJobIdOrderBySceneIndexAsc(jobId);
        if (scenes.isEmpty()) {
            throw new IllegalArgumentException("This legacy job has no per-scene records and cannot be resumed.");
        }

        VideoScene nextScene = scenes.stream()
                .filter(s -> !"COMPLETE".equalsIgnoreCase(s.getStatus()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("All scenes are already complete for job " + jobId));

        int remainingSeconds = scenes.stream()
                .filter(s -> !"COMPLETE".equalsIgnoreCase(s.getStatus()))
                .mapToInt(s -> s.getDurationSeconds() != null ? s.getDurationSeconds() : MAX_SCENE_SECONDS)
                .sum();
        int remainingCredits = calculateCredits(remainingSeconds, job.getResolution(), Boolean.TRUE.equals(job.getAudio()), job.getModel());

        userCreditClient.deductCredits(userId, remainingCredits);
        try {
            nextScene.setRetryCount(0);
            nextScene.setErrorMessage(null);
            submitSceneToMagicHour(job, scenes, nextScene);
            log.info("Resumed job {} from scene {}/{}", jobId, nextScene.getSceneNumber(), scenes.size());
            return job;
        } catch (Exception e) {
            userCreditClient.refundCredits(userId, remainingCredits);
            throw new RuntimeException("Failed to resume job " + jobId + ": " + e.getMessage(), e);
        }
    }

    @Scheduled(fixedDelay = 8000)
    public void pollActiveVideoJobs() {
        List<VideoGenerationJob> activeJobs = jobRepository.findByStatusIn(
                List.of("QUEUED", "RENDERING", "queued", "rendering")
        );

        for (VideoGenerationJob job : activeJobs) {
            List<VideoScene> scenes = sceneRepository.findByJobIdOrderBySceneIndexAsc(job.getId());
            if (scenes.isEmpty()) {
                pollLegacyJob(job);
            } else {
                pollSceneBasedJob(job, scenes);
            }
        }
    }

    private void pollSceneBasedJob(VideoGenerationJob job, List<VideoScene> scenes) {
        VideoScene activeScene = scenes.stream()
                .filter(s -> "QUEUED".equalsIgnoreCase(s.getStatus()) || "RENDERING".equalsIgnoreCase(s.getStatus()))
                .findFirst()
                .orElse(null);

        if (activeScene == null) {
            // If all scenes are complete, stitch; otherwise submit next pending scene
            VideoScene nextPending = scenes.stream()
                    .filter(s -> "PENDING".equalsIgnoreCase(s.getStatus()))
                    .findFirst()
                    .orElse(null);
            try {
                if (nextPending != null) {
                    submitSceneToMagicHour(job, scenes, nextPending);
                } else if (scenes.stream().allMatch(s -> "COMPLETE".equalsIgnoreCase(s.getStatus()))) {
                    finalizeMultiSceneJob(job, scenes);
                }
            } catch (Exception e) {
                log.error("Error advancing pending scenes for job {}: {}", job.getId(), e.getMessage(), e);
            }
            return;
        }

        String segmentKey = (activeScene.getApiKeyUsed() != null && !activeScene.getApiKeyUsed().isBlank())
                ? activeScene.getApiKeyUsed()
                : ((job.getActiveApiKey() != null && !job.getActiveApiKey().isBlank())
                ? job.getActiveApiKey()
                : keyManager.getCurrentKey());

        try {
            MagicHourProjectStatusResponse statusResp = magicHourClient.getProjectStatus(
                    "Bearer " + segmentKey, activeScene.getExternalProjectId()
            );
            String currentStatus = statusResp.status().toUpperCase();

            if ("COMPLETE".equals(currentStatus) && statusResp.downloads() != null && !statusResp.downloads().isEmpty()) {
                String segmentUrl = statusResp.downloads().get(0).url();
                handleSceneCompletion(job, scenes, activeScene, segmentUrl);

            } else if ("ERROR".equals(currentStatus) || "FAILED".equals(currentStatus) || "CANCELED".equals(currentStatus)) {
                handleSceneFailure(job, scenes, activeScene, "Magic Hour status: " + currentStatus);

            } else {
                if (!currentStatus.equalsIgnoreCase(activeScene.getStatus())) {
                    activeScene.setStatus(currentStatus);
                    sceneRepository.save(activeScene);
                }
                if (!currentStatus.equalsIgnoreCase(job.getStatus())) {
                    job.setStatus(currentStatus);
                    jobRepository.save(job);
                }
            }
        } catch (Exception e) {
            log.error("Error polling Magic Hour project {} (job {}, scene {}/{}): {}",
                    activeScene.getExternalProjectId(), job.getId(), activeScene.getSceneNumber(), scenes.size(), e.getMessage());
            if (e.getMessage() != null && e.getMessage().contains("402 Payment Required")) {
                handleSceneFailure(job, scenes, activeScene, e.getMessage());
            }
        }
    }

    private void handleSceneCompletion(
            VideoGenerationJob job, List<VideoScene> scenes, VideoScene completedScene, String segmentUrl) throws Exception {

        if (scenes.size() == 1) {
            completedScene.setStatus("COMPLETE");
            completedScene.setDownloadUrl(segmentUrl);
            sceneRepository.save(completedScene);

            job.setCompletedSegments(1);
            job.setStatus("COMPLETE");
            job.setDownloadUrl(segmentUrl);
            job.setCurrentSceneSummary("Completed");
            jobRepository.save(job);

            videoSavePublisher.publishVideoForSaving(new SaveVideoRequest(
                    job.getUserId(),
                    job.getId(),
                    job.getExternalProjectId(),
                    job.getName(),
                    job.getPrompt(),
                    job.getDurationSeconds(),
                    segmentUrl
            ));
            return;
        }

        Path workDir = ensureWorkDir(job);
        Path clipFile = workDir.resolve("segment_" + completedScene.getSceneIndex() + ".mp4");
        if (!Files.exists(clipFile) || Files.size(clipFile) == 0) {
            downloadFile(segmentUrl, clipFile);
        }

        completedScene.setStatus("COMPLETE");
        completedScene.setDownloadUrl(segmentUrl);
        completedScene.setClipPath(clipFile.toAbsolutePath().toString());
        sceneRepository.save(completedScene);

        int completedCount = (int) scenes.stream()
                .filter(s -> "COMPLETE".equalsIgnoreCase(s.getStatus()))
                .count();
        job.setCompletedSegments(completedCount);

        VideoScene nextScene = scenes.stream()
                .filter(s -> "PENDING".equalsIgnoreCase(s.getStatus()))
                .findFirst()
                .orElse(null);

        if (nextScene != null) {
            try {
                submitSceneToMagicHour(job, scenes, nextScene);
            } catch (Exception ex) {
                log.error("Failed submitting next scene {}/{} for job {}: {}",
                        nextScene.getSceneNumber(), scenes.size(), job.getId(), ex.getMessage(), ex);
                handleSceneFailure(job, scenes, nextScene, ex.getMessage());
            }
        } else {
            finalizeMultiSceneJob(job, scenes);
        }
    }

    private void submitSceneToMagicHour(
            VideoGenerationJob job, List<VideoScene> scenes, VideoScene targetScene) throws Exception {

        Path workDir = ensureWorkDir(job);
        int sceneIdx = targetScene.getSceneIndex();
        int sceneDur = targetScene.getDurationSeconds() != null ? targetScene.getDurationSeconds() : MAX_SCENE_SECONDS;
        String effectiveModel = (job.getModel() != null && !job.getModel().isBlank())
                ? job.getModel()
                : ((scenes.size() > 1) ? "minimax-h3" : "ltx-2.5");
        boolean segAudio = Boolean.TRUE.equals(job.getAudio()) && !effectiveModel.toLowerCase().contains("wan-2");

        int segmentCost = calculateCredits(sceneDur, job.getResolution(), segAudio, effectiveModel);

        // If all keys have lower balance than full scene cost, gracefully trim only if affordable (>=2s)
        String bestKey = selectBestKeyForSegment(segmentCost);
        int availableCredits = getAvailableCreditsForKey(bestKey);
        if (availableCredits < segmentCost && availableCredits > 0) {
            int perSecRate = calculateCredits(1, job.getResolution(), segAudio, effectiveModel);
            int maxAffordableSeconds = availableCredits / Math.max(1, perSecRate);
            if (maxAffordableSeconds >= 2 && maxAffordableSeconds < sceneDur) {
                log.warn("Key {} only has {} credits; trimming scene {}/{} of job {} from {}s to {}s",
                        MagicHourKeyManager.mask(bestKey), availableCredits,
                        targetScene.getSceneNumber(), scenes.size(), job.getId(), sceneDur, maxAffordableSeconds);
                sceneDur = maxAffordableSeconds;
                segmentCost = calculateCredits(sceneDur, job.getResolution(), segAudio, effectiveModel);
                targetScene.setDurationSeconds(sceneDur);
            }
        }

        int currentConsecutiveI2v = job.getConsecutiveI2vCount() != null ? job.getConsecutiveI2vCount() : 0;
        boolean forceFreshAnchor = (sceneIdx == 0)
                || Boolean.TRUE.equals(targetScene.getFreshAnchor())
                || currentConsecutiveI2v >= MAX_CONSECUTIVE_I2V_CHAIN;

        Path lastFramePng = null;
        if (!forceFreshAnchor) {
            VideoScene prevScene = scenes.stream()
                    .filter(s -> s.getSceneIndex() == sceneIdx - 1)
                    .findFirst()
                    .orElse(null);

            if (prevScene != null) {
                Path prevClip = (prevScene.getClipPath() != null && !prevScene.getClipPath().isBlank())
                        ? Paths.get(prevScene.getClipPath())
                        : workDir.resolve("segment_" + (sceneIdx - 1) + ".mp4");

                if ((!Files.exists(prevClip) || Files.size(prevClip) == 0)
                        && prevScene.getDownloadUrl() != null && !prevScene.getDownloadUrl().isBlank()) {
                    try {
                        downloadFile(prevScene.getDownloadUrl(), prevClip);
                    } catch (Exception dlEx) {
                        log.warn("Could not re-download previous clip for job {} scene {}: {}",
                                job.getId(), prevScene.getSceneNumber(), dlEx.getMessage());
                    }
                }

                if (Files.exists(prevClip) && Files.size(prevClip) > 0) {
                    Path frameTarget = workDir.resolve("frame_" + (sceneIdx - 1) + ".png");
                    if (!Files.exists(frameTarget) || Files.size(frameTarget) == 0) {
                        videoStitcherUtil.extractLastFrame(prevClip, frameTarget);
                    }
                    lastFramePng = frameTarget;
                }
            }
        }

        final int finalDuration = sceneDur;
        final boolean finalAudio = segAudio;
        final Path frameForI2v = lastFramePng;
        final String scenePrompt = targetScene.getPrompt();
        final String clipName = job.getName() + "-scene-" + targetScene.getSceneNumber();

        SubmissionResult nextResp;
        boolean usedI2v;

        if (frameForI2v != null) {
            usedI2v = true;
            nextResp = submitWithKeyPool(segmentCost, (bearer, rawKey) -> {
                try {
                    String uploadedImagePath = uploadFrameToMagicHour(frameForI2v, bearer);
                    MagicHourImageToVideoRequest nextReq = new MagicHourImageToVideoRequest(
                            clipName,
                            finalDuration,
                            job.getResolution(),
                            effectiveModel,
                            finalAudio,
                            new MagicHourImageToVideoRequest.Assets(uploadedImagePath),
                            new MagicHourImageToVideoRequest.Style(scenePrompt)
                    );
                    return magicHourClient.createImageToVideo(bearer, nextReq);
                } catch (Exception e) {
                    if (e instanceof RuntimeException re) throw re;
                    throw new RuntimeException(e);
                }
            });
        } else {
            usedI2v = false;
            MagicHourTextToVideoRequest t2vReq = new MagicHourTextToVideoRequest(
                    clipName,
                    finalDuration,
                    job.getAspectRatio() != null ? job.getAspectRatio() : "16:9",
                    job.getResolution(),
                    effectiveModel,
                    finalAudio,
                    new MagicHourTextToVideoRequest.Style(scenePrompt)
            );
            nextResp = submitWithKeyPool(segmentCost, (bearer, rawKey) -> magicHourClient.createTextToVideo(bearer, t2vReq));
        }

        targetScene.setExternalProjectId(nextResp.response().id());
        targetScene.setApiKeyUsed(nextResp.usedApiKey());
        targetScene.setStatus("QUEUED");
        targetScene.setErrorMessage(null);
        sceneRepository.save(targetScene);

        job.setExternalProjectId(nextResp.response().id());
        job.setActiveApiKey(nextResp.usedApiKey());
        job.setConsecutiveI2vCount(usedI2v ? currentConsecutiveI2v + 1 : 0);
        job.setCurrentSceneSummary("Scene " + targetScene.getSceneNumber() + "/" + scenes.size()
                + (usedI2v ? " [I2V]: " : " [T2V Anchor]: ") + targetScene.getActionSummary());
        job.setStatus("RENDERING");
        jobRepository.save(job);

        logMagicHourCreditTrace(
                job.getId(), targetScene.getSceneNumber(), scenes.size(),
                usedI2v ? "I2V" : "T2V",
                effectiveModel, job.getResolution(), finalDuration, finalAudio,
                segmentCost, nextResp
        );

        log.info("Submitted job {} scene {}/{} via {} (project={}, duration={}s, key={})",
                job.getId(), targetScene.getSceneNumber(), scenes.size(),
                usedI2v ? "I2V" : "T2V", nextResp.response().id(), finalDuration,
                MagicHourKeyManager.mask(nextResp.usedApiKey()));
    }

    private void handleSceneFailure(
            VideoGenerationJob job, List<VideoScene> scenes, VideoScene failedScene, String reason) {
        int retries = failedScene.getRetryCount() != null ? failedScene.getRetryCount() : 0;
        if (retries < MAX_SCENE_RETRIES) {
            failedScene.setRetryCount(retries + 1);
            failedScene.setErrorMessage(reason);
            log.warn("Job {} scene {}/{} failed ({}). Auto-retrying attempt {}/{}",
                    job.getId(), failedScene.getSceneNumber(), scenes.size(), reason, retries + 1, MAX_SCENE_RETRIES);
            try {
                submitSceneToMagicHour(job, scenes, failedScene);
                return;
            } catch (Exception retryEx) {
                reason = reason + " | Retry failed: " + retryEx.getMessage();
            }
        }

        failedScene.setStatus("FAILED");
        failedScene.setErrorMessage(reason);
        sceneRepository.save(failedScene);

        int completedCount = (int) scenes.stream()
                .filter(s -> "COMPLETE".equalsIgnoreCase(s.getStatus()))
                .count();
        job.setCompletedSegments(completedCount);
        job.setStatus("FAILED");
        job.setCurrentSceneSummary("Failed at Scene " + failedScene.getSceneNumber() + "/" + scenes.size());
        jobRepository.save(job);

        int refundAmount;
        if (completedCount == 0) {
            refundAmount = job.getCreditsCharged() != null ? job.getCreditsCharged() : 0;
        } else {
            int uncompletedSeconds = scenes.stream()
                    .filter(s -> !"COMPLETE".equalsIgnoreCase(s.getStatus()))
                    .mapToInt(s -> s.getDurationSeconds() != null ? s.getDurationSeconds() : MAX_SCENE_SECONDS)
                    .sum();
            int calculatedUncompleted = calculateCredits(
                    uncompletedSeconds, job.getResolution(), Boolean.TRUE.equals(job.getAudio()), job.getModel());
            refundAmount = Math.min(job.getCreditsCharged() != null ? job.getCreditsCharged() : calculatedUncompleted, calculatedUncompleted);
        }

        if (refundAmount > 0) {
            try {
                userCreditClient.refundCredits(job.getUserId(), refundAmount);
            } catch (Exception refundEx) {
                log.error("Failed refunding {} credits for job {}: {}", refundAmount, job.getId(), refundEx.getMessage());
            }
        }
        log.error("Job {} permanently failed at scene {}/{} ({} scenes completed, refunded {} credits): {}",
                job.getId(), failedScene.getSceneNumber(), scenes.size(), completedCount, refundAmount, reason);
    }

    private void finalizeMultiSceneJob(VideoGenerationJob job, List<VideoScene> scenes) throws Exception {
        Path workDir = ensureWorkDir(job);
        List<Path> clips = new ArrayList<>(scenes.size());
        for (VideoScene s : scenes) {
            Path clip = (s.getClipPath() != null && !s.getClipPath().isBlank())
                    ? Paths.get(s.getClipPath())
                    : workDir.resolve("segment_" + s.getSceneIndex() + ".mp4");
            if (!Files.exists(clip) && s.getDownloadUrl() != null && !s.getDownloadUrl().isBlank()) {
                downloadFile(s.getDownloadUrl(), clip);
            }
            clips.add(clip);
        }

        Path savedRoot = Paths.get(SHARED_SAVED_DIR);
        Files.createDirectories(savedRoot);
        String mergedFileName = "merged_" + job.getId() + ".mp4";
        Path mergedFile = savedRoot.resolve(mergedFileName);

        videoStitcherUtil.concatenateClipsFast(clips, workDir, mergedFile);

        int actualDuration = scenes.stream()
                .mapToInt(s -> s.getDurationSeconds() != null ? s.getDurationSeconds() : MAX_SCENE_SECONDS)
                .sum();

        String sharedFileUri = mergedFile.toUri().toString();
        job.setCompletedSegments(scenes.size());
        job.setDurationSeconds(actualDuration);
        job.setStatus("COMPLETE");
        job.setCurrentSceneSummary("Completed (" + scenes.size() + " scenes stitched)");
        job.setDownloadUrl("/api/videos/saved/stream-file/" + mergedFileName);
        jobRepository.save(job);

        videoSavePublisher.publishVideoForSaving(new SaveVideoRequest(
                job.getUserId(),
                job.getId(),
                "merged_" + job.getId(),
                job.getName(),
                job.getPrompt(),
                actualDuration,
                sharedFileUri
        ));

        log.info("Finalized multi-scene job {}: {} clips stitched into {}", job.getId(), clips.size(), mergedFileName);
    }

    private Path ensureWorkDir(VideoGenerationJob job) throws IOException {
        if (job.getWorkDirPath() != null && !job.getWorkDirPath().isBlank()) {
            Path existing = Paths.get(job.getWorkDirPath());
            Files.createDirectories(existing);
            return existing;
        }
        Path chainRoot = Paths.get(SHARED_CHAIN_DIR);
        Files.createDirectories(chainRoot);
        Path workDir = Files.createTempDirectory(chainRoot, "ai_vid_chain_");
        job.setWorkDirPath(workDir.toAbsolutePath().toString());
        jobRepository.save(job);
        return workDir;
    }

    // Legacy fallback for any pre-existing jobs created before video_generation_scenes table existed
    private void pollLegacyJob(VideoGenerationJob job) {
        String segmentKey = (job.getActiveApiKey() != null && !job.getActiveApiKey().isBlank())
                ? job.getActiveApiKey()
                : keyManager.getCurrentKey();

        try {
            MagicHourProjectStatusResponse statusResp = magicHourClient.getProjectStatus(
                    "Bearer " + segmentKey, job.getExternalProjectId()
            );
            String currentStatus = statusResp.status().toUpperCase();

            if ("COMPLETE".equals(currentStatus) && statusResp.downloads() != null && !statusResp.downloads().isEmpty()) {
                String segmentUrl = statusResp.downloads().get(0).url();

                if (job.getTotalSegments() == null || job.getTotalSegments() <= 1) {
                    job.setCompletedSegments(1);
                    job.setStatus("COMPLETE");
                    job.setDownloadUrl(segmentUrl);
                    jobRepository.save(job);

                    videoSavePublisher.publishVideoForSaving(new SaveVideoRequest(
                            job.getUserId(),
                            job.getId(),
                            job.getExternalProjectId(),
                            job.getName(),
                            job.getPrompt(),
                            job.getDurationSeconds(),
                            segmentUrl
                    ));
                } else {
                    handleLegacyMultiSegmentProgress(job, segmentUrl);
                }
            } else if ("ERROR".equals(currentStatus) || "FAILED".equals(currentStatus) || "CANCELED".equals(currentStatus)) {
                job.setStatus("FAILED");
                jobRepository.save(job);
                userCreditClient.refundCredits(job.getUserId(), job.getCreditsCharged());
            } else {
                job.setStatus(currentStatus);
                jobRepository.save(job);
            }
        } catch (Exception e) {
            log.error("Error polling legacy Magic Hour project {} (job {}): {}", job.getExternalProjectId(), job.getId(), e.getMessage());
            if (e.getMessage() != null && e.getMessage().contains("402 Payment Required")) {
                job.setStatus("FAILED");
                jobRepository.save(job);
                userCreditClient.refundCredits(job.getUserId(), job.getCreditsCharged());
            }
        }
    }

    private void handleLegacyMultiSegmentProgress(VideoGenerationJob job, String finishedSegmentUrl) throws Exception {
        Path workDir = ensureWorkDir(job);
        int segIndex = job.getCompletedSegments() != null ? job.getCompletedSegments() : 0;
        Path clipFile = workDir.resolve("segment_" + segIndex + ".mp4");
        if (!Files.exists(clipFile)) {
            downloadFile(finishedSegmentUrl, clipFile);
        }

        int nextCompleted = segIndex + 1;
        if (nextCompleted < job.getTotalSegments()) {
            Path lastFrame = workDir.resolve("frame_" + segIndex + ".png");
            if (!Files.exists(lastFrame)) {
                videoStitcherUtil.extractLastFrame(clipFile, lastFrame);
            }

            int remainingSeconds = Math.max(5, job.getDurationSeconds() - (nextCompleted * MAX_SCENE_SECONDS));
            int nextDuration = Math.min(MAX_SCENE_SECONDS, remainingSeconds);
            String continuationModel = (job.getModel() != null && !job.getModel().isBlank()) ? job.getModel() : "minimax-h3";
            boolean segAudio = Boolean.TRUE.equals(job.getAudio()) && !continuationModel.toLowerCase().contains("wan-2");
            int nextSegmentCost = calculateCredits(nextDuration, job.getResolution(), segAudio, continuationModel);

            final int finalDuration = nextDuration;
            final boolean finalAudio = segAudio;
            String nextPrompt = job.getPrompt() + " (part " + (nextCompleted + 1) + " of " + job.getTotalSegments() + ", seamless continuation)";

            SubmissionResult nextResp = submitWithKeyPool(nextSegmentCost, (bearer, rawKey) -> {
                try {
                    String uploadedImagePath = uploadFrameToMagicHour(lastFrame, bearer);
                    MagicHourImageToVideoRequest nextReq = new MagicHourImageToVideoRequest(
                            job.getName() + "-part-" + (nextCompleted + 1),
                            finalDuration,
                            job.getResolution(),
                            continuationModel,
                            finalAudio,
                            new MagicHourImageToVideoRequest.Assets(uploadedImagePath),
                            new MagicHourImageToVideoRequest.Style(nextPrompt)
                    );
                    return magicHourClient.createImageToVideo(bearer, nextReq);
                } catch (Exception e) {
                    if (e instanceof RuntimeException re) throw re;
                    throw new RuntimeException(e);
                }
            });

            logMagicHourCreditTrace(
                    job.getId(), nextCompleted + 1, job.getTotalSegments(), "I2V-LEGACY",
                    continuationModel, job.getResolution(), finalDuration, finalAudio,
                    nextSegmentCost, nextResp
            );

            job.setCompletedSegments(nextCompleted);
            job.setExternalProjectId(nextResp.response().id());
            job.setActiveApiKey(nextResp.usedApiKey());
            job.setStatus("RENDERING");
            jobRepository.save(job);
        } else {
            job.setCompletedSegments(nextCompleted);
            List<Path> clips = new ArrayList<>();
            for (int i = 0; i < job.getTotalSegments(); i++) {
                clips.add(workDir.resolve("segment_" + i + ".mp4"));
            }

            Path savedRoot = Paths.get(SHARED_SAVED_DIR);
            Files.createDirectories(savedRoot);
            String mergedFileName = "merged_" + job.getId() + ".mp4";
            Path mergedFile = savedRoot.resolve(mergedFileName);
            videoStitcherUtil.concatenateClipsFast(clips, workDir, mergedFile);

            String sharedFileUri = mergedFile.toUri().toString();
            job.setStatus("COMPLETE");
            job.setDownloadUrl("/api/videos/saved/stream-file/" + mergedFileName);
            jobRepository.save(job);

            videoSavePublisher.publishVideoForSaving(new SaveVideoRequest(
                    job.getUserId(),
                    job.getId(),
                    "merged_" + job.getId(),
                    job.getName(),
                    job.getPrompt(),
                    job.getDurationSeconds(),
                    sharedFileUri
            ));
        }
    }

    private SavedImageFile saveDataUrlToFile(String rawDataUrl, Path workDir, String baseName) throws IOException {
        if (rawDataUrl == null || rawDataUrl.isBlank()) {
            return null;
        }
        String trimmed = rawDataUrl.trim();
        String contentType = "image/jpeg";
        String ext = "jpg";
        String base64 = trimmed;

        if (trimmed.startsWith("data:")) {
            int commaIdx = trimmed.indexOf(',');
            if (commaIdx < 0) return null;
            String header = trimmed.substring(5, commaIdx);
            int semiIdx = header.indexOf(';');
            String parsedType = (semiIdx >= 0 ? header.substring(0, semiIdx) : header).trim().toLowerCase();
            if ("image/png".equals(parsedType)) {
                contentType = "image/png";
                ext = "png";
            } else if ("image/webp".equals(parsedType)) {
                contentType = "image/webp";
                ext = "webp";
            } else {
                contentType = "image/jpeg";
                ext = "jpg";
            }
            base64 = trimmed.substring(commaIdx + 1);
        }

        byte[] bytes = Base64.getDecoder().decode(base64.replaceAll("\\s+", ""));
        Path target = workDir.resolve(baseName + "." + ext);
        Files.write(target, bytes);
        return new SavedImageFile(target, ext, contentType);
    }

    private String uploadFrameToMagicHour(Path pngFile, String bearerToken) throws Exception {
        return uploadImageToMagicHour(pngFile, "png", "image/png", bearerToken);
    }

    private String uploadImageToMagicHour(Path imageFile, String ext, String contentType, String bearerToken) throws Exception {
        UploadUrlsResponse urlsResp = magicHourClient.createUploadUrls(
                bearerToken,
                new UploadUrlsRequest(List.of(new UploadUrlsRequest.UploadItemRequest("image", ext)))
        );
        UploadUrlsResponse.UploadItemResponse item = urlsResp.items().get(0);

        HttpClient client = HttpClient.newHttpClient();
        HttpRequest putReq = HttpRequest.newBuilder()
                .uri(URI.create(item.uploadUrl()))
                .header("Content-Type", contentType)
                .PUT(HttpRequest.BodyPublishers.ofFile(imageFile))
                .build();
        HttpResponse<Void> putRes = client.send(putReq, HttpResponse.BodyHandlers.discarding());
        if (putRes.statusCode() >= 300) {
            throw new RuntimeException("Failed uploading image to Magic Hour: HTTP " + putRes.statusCode());
        }
        return item.filePath();
    }

    private void downloadFile(String url, Path target) throws IOException {
        try (InputStream in = URI.create(url).toURL().openStream()) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public Map<String, Object> getMagicHourRemainingCredits() {
        List<String> keys = keyManager.getAllConfiguredKeys();
        List<Object> perKey = new ArrayList<>();
        int totalCredits = 0;

        for (String key : keys) {
            try {
                Map<String, Object> acc = magicHourClient.getMagicHourAccountCredits("Bearer " + key);
                int credits = extractNumericCredits(acc);
                totalCredits += credits;
                Map<String, Object> entry = new HashMap<>();
                entry.put("key", MagicHourKeyManager.mask(key));
                entry.put("credits", credits);
                entry.put("account", acc);
                perKey.add(entry);
            } catch (Exception e) {
                Map<String, Object> entry = new HashMap<>();
                entry.put("key", MagicHourKeyManager.mask(key));
                entry.put("error", e.getMessage());
                perKey.add(entry);
            }
        }
        Map<String, Object> result = new HashMap<>();
        result.put("totalCombinedCredits", totalCredits);
        result.put("activeKeyCount", keys.size());
        result.put("keys", perKey);
        return result;
    }
}