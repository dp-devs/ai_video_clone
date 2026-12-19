package com.digi.video.generation.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

public class DirectorModels {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CharacterInput(
            String name,           // e.g., "Chintu"
            String description,    // e.g., "22yo Indian guy, curly hair, yellow hoodie, round glasses"
            String referenceImage  // Optional base64 data URL ("data:image/jpeg;base64,...")
    ) {
        public CharacterInput(String name, String description) {
            this(name, description, null);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DirectorRequest(
            String idea,
            Integer sceneCount,
            Integer targetDurationSeconds, // Time-range option in seconds (15, 30, 60, 120, 180, 300)
            String style,
            List<CharacterInput> characters, // Optional user-defined characters (with optional per-character photo)
            String sceneMode,                // "DYNAMIC" (full script verbatim) or "FIXED" (default)
            String startImage                // Optional base64 data URL for Scene 1 I2V / location visual lock
    ) {
        public DirectorRequest(
                String idea,
                Integer sceneCount,
                Integer targetDurationSeconds,
                String style,
                List<CharacterInput> characters
        ) {
            this(idea, sceneCount, targetDurationSeconds, style, characters, "FIXED", null);
        }

        public DirectorRequest(
                String idea,
                Integer sceneCount,
                Integer targetDurationSeconds,
                String style,
                List<CharacterInput> characters,
                String sceneMode
        ) {
            this(idea, sceneCount, targetDurationSeconds, style, characters, sceneMode, null);
        }

        public boolean isDynamicMode() {
            return "DYNAMIC".equalsIgnoreCase(sceneMode);
        }

        public int resolvedSceneCount() {
            if (targetDurationSeconds != null && targetDurationSeconds > 0) {
                int clampedSeconds = Math.max(5, Math.min(300, targetDurationSeconds));
                return Math.max(1, (int) Math.ceil(clampedSeconds / 5.0));
            }
            if (sceneCount != null && sceneCount > 0) {
                return Math.min(60, sceneCount);
            }
            return 3;
        }

        public int resolvedTargetDurationSeconds() {
            return resolvedSceneCount() * 5;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record StoryboardResponse(
            String title,
            String characterBible,
            String visualStyle,
            List<ScenePlan> scenes
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ScenePlan(
            int sceneNumber,
            int durationSeconds,
            String actionSummary,
            String magicHourPrompt,
            String cameraMovement,
            Boolean freshAnchor // True on Scene 1 or new chapter/location to prevent long-video I2V drift
    ) {}
}