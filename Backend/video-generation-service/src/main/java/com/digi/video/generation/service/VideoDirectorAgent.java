package com.digi.video.generation.service;

import com.digi.video.generation.dto.DirectorModels.DirectorRequest;
import com.digi.video.generation.dto.DirectorModels.ScenePlan;
import com.digi.video.generation.dto.DirectorModels.StoryboardResponse;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
public class VideoDirectorAgent {

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    @Value("${anthropic.api-key}")
    private String apiKey;

    @Value("${anthropic.model}")
    private String model;

    @Value("${anthropic.url}")
    private String apiUrl;

    private static final int MAX_LOG_LENGTH = 35000;
    private static final int SCENE_DURATION_SECONDS = 5;
    private static final int BATCH_SIZE = 6; // 6 scenes = 30 seconds per batch
    private static final int MAX_DYNAMIC_SCENES = 15; // max 75 seconds in Dynamic Full-Script mode

    private static final String DIRECTOR_SYSTEM_PROMPT = """
            You are an expert cinematic AI video director creating self-contained scene prompts for AI video generation (5-second clips per scene).

            0. DYNAMIC ADAPTATION & REFERENCE IMAGES (FOLLOW USER INTENT, NEVER FORCE UNREQUESTED ELEMENTS):
            - IGNORE META TEXT: If the user's input describes a reel's comments, viewer reactions online, creator replies, or mentions "it's AI" / "viral reel", completely ignore that meta-commentary and direct ONLY the on-screen visual and audio story.
            - REFERENCE IMAGES (HIGHEST VISUAL AUTHORITY WHEN ATTACHED):
              * If a [Start / Location Reference Image] is attached: study its exact architecture, stonework, shapes, colors, lighting, weather, and camera angle. Lock that exact environment and lighting into 'visualStyle' and 'characterBible'. Scene 1 will be animated directly FROM this image via Image-to-Video, so write Scene 1's magicHourPrompt as natural motion emerging directly from that exact opening frame (do not contradict its camera angle or lighting). Repeat the exact landmark architecture in every subsequent wide shot where it appears.
              * If one or more [Character Reference Image: <Name>] photos are attached: inspect each photo closely and extract hyper-specific visual traits (exact face shape, age, skin tone, hair/beard/ears, outfit fabric, colors, patterns, accessories) into 'characterBible' and repeat those exact traits verbatim in every scene where that character appears.
            - CHARACTERS (ONLY LOCK WHAT THE USER ASKED FOR):
              * If the user gives named/recurring characters, a conversation, or Custom Characters, lock their exact face, build, outfit, and visual anchors verbatim across every scene they appear in.
              * If the user asks for an anonymous crowd, scenery, product, creature, or visual spectacle without specific human leads, NEVER invent fake named foreground humans (no made-up "Rohit/Sunita/Dadaji" pinned across every scene). Instead, lock the primary visual subjects/landmarks/creatures/deities in 'characterBible' and keep crowds organic and anonymous.
            - DIALOGUE (MATCH USER'S SCRIPT DENSITY):
              * If the user provides a dialogue-heavy script or comedy skit: preserve dialogues verbatim, 1 speaker per scene, target 10-14 spoken words per 5s clip delivered IMMEDIATELY from frame 1 at a brisk pace (4.3-4.6s, zero dead air).
              * If the user provides a visual-first prompt, montage, silent scene, or only a few short exclamations/chants: NEVER invent forced filler dialogue on visual/detail shots. Let visuals breathe with rich ambient audio and place spoken lines/off-screen voices ONLY on the beats where the user intended speech.
            - CAMERA & FRAMING (ADAPT PER SHOT):
              * During continuous character-to-character dialogue exchanges, keep co-present interacting characters in a fixed non-crossing LEFT-to-RIGHT order on the same equal-scale midground depth plane with steady eye-level framing.
              * Whenever the story calls for visual reveals, macro/detail shots, sweeping pull-backs, massive scale contrast, or montage cuts, freely use dynamic cinematic framing and set "freshAnchor": true on major subject or scale switches so I2V never morphs unrelated subjects.

            1. DIALOGUE PRESERVATION & SCENE MODE DISCIPLINE:
            - In DYNAMIC mode: NEVER delete, summarize, or tone down user-provided dialogue lines or key visual reveal beats. Dynamically choose the exact number of scenes needed (up to the requested max) to cover the ENTIRE script or visual sequence cleanly. For long dialogue lines (>14 words), split naturally across two consecutive scenes with the same speaker and a subtle framing shift.
            - In FIXED mode: Follow the exact requested scene count. Preserve key punchlines or visual reveal beats; tighten long dialogue or condense secondary shots ONLY as needed to fit cleanly.
            - Output all spoken dialogue or crowd exclamations in the exact language of the user's idea (even if written in Romanized form) in its NATIVE script inside double quotes (e.g., Devanagari Hindi: "...").

            2. STRICT TRAIT LOCK, POSITIVE DESCRIPTIONS & CLEAN-FRAME DISCIPLINE:
            - MANDATORY TRAIT LOCK IN EVERY CLOSE-UP & WIDE SHOT: Whenever a recurring subject/character/deity/creature appears (even in an extreme close-up like eyes or a distant wide shot behind a landmark), ALWAYS repeat its core non-negotiable visual traits verbatim in that scene's prompt (e.g., exact skin color like "deep blue skin", hair/headgear like "wild matted dark jata locks with bare unadorned head", exact landmark architecture). Never omit skin color, hair, or landmark architecture in close-ups or final shots.
            - POSITIVE VISUAL DESCRIPTIONS ONLY (NEVER USE NEGATIVE PHRASING IN magicHourPrompt):
              * Video models ignore "no / do not" and accidentally render forbidden words. NEVER write the words "subtitles", "captions", "text", "signboards", "UI overlays", or "do not show" inside magicHourPrompt. Instead, describe only what IS visually present and close with "clean borderless cinema frame, pure unobstructed photography".
              * Use concrete organic visual terms for creatures/anatomy (e.g., "curving scaly king cobra torso slithering through snow" instead of "massive black coils thicker than pillars", which video models misread as industrial pipes; and "classic elongated hooded Indian king cobra" instead of "wide circular flared hood").
              * Do NOT hardcode aspect ratio (like "vertical 9:16" or "16:9") inside magicHourPrompt — aspect ratio is handled by the video engine.
            - If the script builds toward a reveal, leave the hidden subject completely unmentioned in earlier scenes, then explicitly choreograph the pull-back / zoom-out reveal on the reveal scene.
            - Keep visual style, color grading, weather/lighting, and lens feel identical across ALL scenes.

            3. SELF-CONTAINED SCENE PROMPT FORMAT:
            Each scene's magicHourPrompt must be fully self-contained and include in order:
            1. Render medium, visual style, weather/lighting, and lens (identical across all scenes).
            2. Shot type / framing + locked subject/character visual descriptions (including core traits like skin color, hair, outfit, and landmark architecture).
            3. Clear continuous visual motion/action + spoken dialogue or off-screen voice ONLY if appropriate for this scene.
            4. Environment/background details + "clean borderless cinema frame, pure unobstructed photography".
            5. Consistent ambient audio/music cue and exact camera movement.

            4. STRICT OUTPUT FORMAT:
            - Return ONLY valid raw JSON with no markdown fences, no commentary, and no extra text before or after the JSON object.
            - Keep every scene's JSON fields strictly matching the required schema:
            {
              "title": "Short catchy title",
              "characterBible": "Exact locked descriptions of recurring characters (for skits) OR primary visual subjects, creatures, deities, and landmarks (for visual/cinematic reels)",
              "visualStyle": "Exact locked visual, weather & lighting style",
              "audioAmbience": "Concise locked background music or natural environmental ambience",
              "scenes": [
                {
                  "sceneNumber": 1,
                  "durationSeconds": 5,
                  "actionSummary": "Short 1-line summary for UI",
                  "location": "Short normalized location name",
                  "presentCharacters": ["Subject1", "Subject2"],
                  "magicHourPrompt": "Detailed self-contained 5-second prompt starting with render style, framing, locked subject/character descriptions, motion, audio ambience, and dialogue/voiceover only where appropriate",
                  "cameraMovement": "e.g., Sweeping crane pull-back / Macro push-in / Steady eye-level medium shot",
                  "freshAnchor": true
                }
              ]
            }
            """;

    private static final String BLUEPRINT_SYSTEM_PROMPT = """
            You are a Master Showrunner for MagicHour Studio planning a multi-minute (1 to 5 minute) video made of 5-second clips.
            Your job is to create the locked Character/Subject Bible, Visual Style, Audio Ambience, and Chapter Outline before individual 5-second scenes are written in batches.
            Rules:
            1. IGNORE any meta-commentary in the user prompt (such as comments section descriptions, "viewers say it's AI", etc.) and plan ONLY the on-screen story.
            2. If reference images are attached (a Start/Location image or per-character photos), inspect them closely and extract their exact architecture, lighting, weather, faces, outfits, and colors into 'characterBible' and 'visualStyle'.
            3. Define an ultra-specific 'characterBible' adapting strictly to the user's idea:
               - Lock recurring named characters ONLY if the idea/custom characters call for them.
               - For visual/cinematic/devotional/spectacle reels (or hybrid visual beats), NEVER invent named random foreground humans; lock the primary visual subjects, landmarks, creatures, or monumental figures in vivid detail and keep crowds anonymous.
               Define 'visualStyle' (strictly matching the user's requested style or attached start image — NEVER force 3D animation unless requested) and 'audioAmbience' that stay completely consistent across the entire video.
            4. Divide the total scenes into sequential chapters of up to 6 scenes (30 seconds) each, distributing the story's pacing evenly across ALL chapters and ALL requested scenes. Stick strictly to the user's plot/reveals; do not invent unrelated side-plots. Keep each 'beatSummary' concise (max 2-3 short sentences). Set "sameLocationAsPrevious": false for Chapter 1, and true for any subsequent chapter that stays in the exact same physical location as the previous chapter.
            5. Return ONLY valid raw JSON (no markdown, no backticks, no extra text):
            {
              "title": "Short catchy title",
              "characterBible": "Exact locked subject/character description",
              "visualStyle": "Exact locked visual & lighting style",
              "audioAmbience": "Concise locked background music or natural environmental ambience",
              "chapters": [
                {
                  "chapterNumber": 1,
                  "startScene": 1,
                  "endScene": 6,
                  "location": "Primary setting for this chapter",
                  "sameLocationAsPrevious": false,
                  "beatSummary": "Exact story events, reveals, or dialogue progression for these 6 scenes"
                }
              ]
            }
            """;

    private record LabeledImage(String label, String mediaType, String base64Data) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record MasterBlueprint(
            String title,
            String characterBible,
            String visualStyle,
            String audioAmbience,
            List<ChapterPlan> chapters
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ChapterPlan(
            int chapterNumber,
            int startScene,
            int endScene,
            String location,
            boolean sameLocationAsPrevious,
            String beatSummary
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawStoryboard(
            String title,
            String characterBible,
            String visualStyle,
            String audioAmbience,
            List<RawScenePlan> scenes
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawScenePlan(
            int sceneNumber,
            Integer durationSeconds,
            String actionSummary,
            String magicHourPrompt,
            String cameraMovement,
            String location,
            List<String> presentCharacters,
            Boolean freshAnchor
    ) {}

    public VideoDirectorAgent(ObjectMapper objectMapper) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(15));
        requestFactory.setReadTimeout(Duration.ofSeconds(600));
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .build();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();
        this.objectMapper = objectMapper;
    }

    public StoryboardResponse createStoryboard(DirectorRequest request) {
        boolean isDynamic = request.isDynamicMode();
        int totalScenes = request.resolvedSceneCount();
        int targetDurationSeconds = totalScenes * SCENE_DURATION_SECONDS;
        String style = (request.style() != null && !request.style().isBlank())
                ? request.style()
                : "Match the visual style described in the user's idea or attached reference image (default: Realistic cinematic live-action)";

        List<LabeledImage> referenceImages = new ArrayList<>();
        boolean hasStartImage = false;
        LabeledImage parsedStart = parseDataUrl("Start / Location Reference Image (exact opening frame for Scene 1 I2V)", request.startImage());
        if (parsedStart != null) {
            referenceImages.add(parsedStart);
            hasStartImage = true;
        }

        StringBuilder charBlock = new StringBuilder();
        if (request.characters() != null && !request.characters().isEmpty()) {
            boolean hasAnyValidChar = false;
            StringBuilder tempChars = new StringBuilder();
            for (var c : request.characters()) {
                if (c.name() != null && !c.name().isBlank()) {
                    hasAnyValidChar = true;
                    String charName = c.name().trim();
                    String desc = (c.description() != null && !c.description().isBlank())
                            ? c.description().trim()
                            : "Match exact appearance from attached reference photo";
                    LabeledImage charImg = parseDataUrl("Character Reference Image: " + charName, c.referenceImage());
                    if (charImg != null) {
                        referenceImages.add(charImg);
                        tempChars.append("- ").append(charName).append(": ").append(desc)
                                .append(" [Reference photo attached above — lock exact face, hair, clothing & colors from photo]\n");
                    } else {
                        tempChars.append("- ").append(charName).append(": ").append(desc).append("\n");
                    }
                }
            }
            if (hasAnyValidChar) {
                charBlock.append("\nMANDATORY USER CHARACTERS (Use these exact names and looks in characterBible & every scene they appear in):\n");
                charBlock.append(tempChars);
            }
        }

        if (hasStartImage) {
            charBlock.append("\nSTART / LOCATION IMAGE ATTACHED: Scene 1 will animate directly from the attached Start / Location Reference Image via Image-to-Video. Match its exact architecture, environment, lighting, weather, and framing in Scene 1 and keep the same landmark look consistent across all later wide shots.\n");
        }

        log.info("Creating storyboard mode={} targetScenes={} referenceImagesCount={} hasStartImage={}",
                isDynamic ? "DYNAMIC" : "FIXED", totalScenes, referenceImages.size(), hasStartImage);

        try {
            if (isDynamic) {
                return generateSingleCallStoryboard(
                        request.idea(),
                        MAX_DYNAMIC_SCENES,
                        MAX_DYNAMIC_SCENES * SCENE_DURATION_SECONDS,
                        style,
                        charBlock.toString(),
                        referenceImages,
                        true
                );
            }
            if (totalScenes <= BATCH_SIZE) {
                return generateSingleCallStoryboard(
                        request.idea(),
                        totalScenes,
                        targetDurationSeconds,
                        style,
                        charBlock.toString(),
                        referenceImages,
                        false
                );
            }
            return generateBatchedLongStoryboard(
                    request.idea(),
                    totalScenes,
                    targetDurationSeconds,
                    style,
                    charBlock.toString(),
                    referenceImages
            );

        } catch (IllegalArgumentException ex) {
            log.warn("VideoDirectorAgent rejected idea: {} | reason={}", truncate(request.idea(), 500), ex.getMessage());
            throw ex;
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("VideoDirectorAgent failed for idea: {}", truncate(request.idea(), 500), ex);
            throw new RuntimeException("Failed to generate storyboard: " + ex.getMessage(), ex);
        }
    }

    private StoryboardResponse generateSingleCallStoryboard(
            String idea,
            int scenes,
            int targetDurationSeconds,
            String style,
            String charBlock,
            List<LabeledImage> referenceImages,
            boolean isDynamic) throws Exception {

        String modeRule = isDynamic
                ? String.format(
                "MODE: DYNAMIC (Full Script / Complete Visual Sequence). Create a compelling video storyboard (strictly 5 seconds per scene). Dynamically choose the exact number of scenes needed (from 1 up to a maximum of %d scenes) so ZERO user-provided dialogues or key visual reveal beats are deleted or dropped. For dialogue skits, split any line over 14 words across two consecutive scenes.",
                MAX_DYNAMIC_SCENES)
                : String.format(
                "MODE: FIXED. Create EXACTLY %d scenes (total %d seconds, strictly 5 seconds per scene). Fit the complete story, visual reveals, and punchlines cleanly into %d scenes; tighten overly long dialogues or combine minor beats ONLY as needed.",
                scenes, targetDurationSeconds, scenes);

        String userPrompt = String.format(
                "%s\n" +
                        "Adapt strictly to what the user's idea actually calls for (dialogue skit, pure visual reveal, or a hybrid of both):\n" +
                        "- Lock recurring characters ONLY if the idea/custom characters call for them; NEVER invent named foreground humans for crowd/visual/spectacle reels—lock the key visual subjects/landmarks instead and keep crowds natural.\n" +
                        "- Use fixed LEFT-to-RIGHT equal-scale midground framing and brisk frame-1 dialogue (10-14 words, 4.3-4.6s, zero dead air, native script) for dialogue scenes; use macro close-ups, sweeping pull-backs, scale contrast, freshAnchor=true on major visual cuts, and cinematic ambient audio (no forced filler speech) for visual/reveal/detail shots.\n" +
                        "- Always repeat core non-negotiable subject traits (exact skin tone, hair/headgear, outfit, landmark architecture) even in extreme close-ups and final wide shots.\n" +
                        "- Start EVERY scene's magicHourPrompt with the exact render medium/style matching the user's request (do not hardcode aspect ratio), include locked audio/ambience in EVERY scene, advance continuous visual motion (no frozen poses), keep movable props cleanly separated, use ONLY positive visual descriptions ending with 'clean borderless cinema frame, pure unobstructed photography' (never write the words 'subtitles', 'text', 'signboards', or 'do not show' inside magicHourPrompt), and ignore any meta-commentary about comments/viewers/AI.\n" +
                        "Idea: %s\nPreferred Style: %s%s",
                modeRule, idea, style, charBlock
        );

        String cleanedJson = callClaudeForJson(DIRECTOR_SYSTEM_PROMPT, userPrompt, scenes, idea, referenceImages);
        RawStoryboard parsed = objectMapper.readValue(cleanedJson, RawStoryboard.class);
        return normalizeStoryboard(parsed, scenes, isDynamic);
    }

    private StoryboardResponse generateBatchedLongStoryboard(
            String idea,
            int totalScenes,
            int targetDurationSeconds,
            String style,
            String charBlock,
            List<LabeledImage> referenceImages) throws Exception {
        int chapterCount = (int) Math.ceil((double) totalScenes / BATCH_SIZE);
        log.info("Generating long-form storyboard: totalDuration={}s, totalScenes={}, chapters={}",
                targetDurationSeconds, totalScenes, chapterCount);

        String blueprintPrompt = String.format(
                "Plan a %d-second video (%d scenes of 5 seconds each) divided into %d sequential chapters (max %d scenes per chapter).\n" +
                        "Idea: %s\nPreferred Style: %s%s",
                targetDurationSeconds, totalScenes, chapterCount, BATCH_SIZE, idea, style, charBlock
        );

        String blueprintJson = callClaudeForJson(BLUEPRINT_SYSTEM_PROMPT, blueprintPrompt, totalScenes, idea, referenceImages);
        MasterBlueprint blueprint = objectMapper.readValue(blueprintJson, MasterBlueprint.class);

        List<ChapterPlan> chapters = (blueprint.chapters() != null && !blueprint.chapters().isEmpty())
                ? blueprint.chapters()
                : buildFallbackChapters(totalScenes, idea);

        List<ScenePlan> allScenes = new ArrayList<>();
        StringBuilder completedScenesLog = new StringBuilder();
        String previousLocation = "";
        String prevSceneLocation = "";
        Set<String> prevSceneCast = Set.of();
        int nextSceneNumber = 1;

        for (int idx = 0; idx < chapters.size() && allScenes.size() < totalScenes; idx++) {
            ChapterPlan chapter = chapters.get(idx);
            int remaining = totalScenes - allScenes.size();
            int batchScenes = Math.min(BATCH_SIZE, remaining);
            int startNum = nextSceneNumber;
            int endNum = startNum + batchScenes - 1;

            String currentLocation = safeText(chapter.location(), "Main location");
            boolean sameAsPrev = (idx > 0) && (chapter.sameLocationAsPrevious() || isSameLocation(previousLocation, currentLocation));
            boolean isNewLocation = (idx == 0) || !sameAsPrev;

            String anchorRule = isNewLocation
                    ? String.format("Set freshAnchor=true for Scene %d (new location) and freshAnchor=true on any major subject/scale cut; otherwise freshAnchor=false for continuous motion shots.", startNum)
                    : String.format("SAME LOCATION as previous scene — set freshAnchor=false for continuous shots across scenes %d to %d, and freshAnchor=true ONLY on major subject/scale switches or cast changes.", startNum, endNum);

            String completedHistory = completedScenesLog.isEmpty()
                    ? "None (Opening of the story)."
                    : completedScenesLog.toString().trim();

            String batchPrompt = String.format(
                    "MODE: FIXED. Generate ONLY Scenes %d to %d (%d scenes total, strictly 5 seconds each) for this multi-minute video.\n" +
                            "LOCKED TITLE: %s\n" +
                            "LOCKED CHARACTER/SUBJECT BIBLE (COPY RELEVANT EXACT TRAITS INTO EVERY SCENE): %s\n" +
                            "LOCKED VISUAL STYLE (START EVERY SCENE PROMPT WITH THIS EXACT RENDER MEDIUM & STYLE): %s\n" +
                            "LOCKED AUDIO AMBIENCE (INCLUDE SUBTLY IN EVERY SCENE TO PREVENT RANDOM SFX): %s\n" +
                            "CURRENT CHAPTER %d (%s): %s\n" +
                            "PREVIOUSLY COMPLETED SCENES (continue seamlessly from the final scene; NEVER repeat completed beats or dialogues):\n%s\n" +
                            "DYNAMIC DIRECTION RULES:\n" +
                            "- Adapt strictly to each scene's intent (dialogue skit, pure visual reveal, or hybrid).\n" +
                            "- For dialogue beats: 1 speaker per scene, target 10-14 spoken words delivered IMMEDIATELY from frame 1 at a brisk pace (4.3-4.6s, zero dead air), native script with speaker tag, co-present interacting characters in fixed LEFT-to-RIGHT equal-scale midground order with steady framing.\n" +
                            "- For visual/reveal/detail beats: NEVER invent named foreground humans or force filler dialogue; use macro close-ups, dramatic pull-backs, monumental scale, anonymous crowds only when visually needed, and place user-provided voices/exclamations in native script only on matching reveal beats.\n" +
                            "- Always repeat core subject traits (exact skin color, hair/headgear, landmark architecture) even in close-ups and wide shots. Use ONLY positive visual descriptions ending with 'clean borderless cinema frame, pure unobstructed photography' (never write 'subtitles', 'text', 'signboards', or 'do not show' inside magicHourPrompt). %s%s",
                    startNum, endNum, batchScenes,
                    safeText(blueprint.title(), "AI Story"),
                    safeText(blueprint.characterBible(), ""),
                    safeText(blueprint.visualStyle(), style),
                    safeText(blueprint.audioAmbience(), "Subtle natural environmental ambience matching the setting"),
                    chapter.chapterNumber(),
                    currentLocation,
                    safeText(chapter.beatSummary(), idea),
                    completedHistory,
                    anchorRule,
                    charBlock
            );

            // Attach raw images on Chapter 1 for direct Scene 1 grounding; subsequent batches rely on the locked bible
            List<LabeledImage> batchImages = (idx == 0) ? referenceImages : List.of();
            String batchJson = callClaudeForJson(DIRECTOR_SYSTEM_PROMPT, batchPrompt, batchScenes, idea, batchImages);
            RawStoryboard batchResp = objectMapper.readValue(batchJson, RawStoryboard.class);

            if (batchResp.scenes() != null) {
                for (int sIdx = 0; sIdx < batchResp.scenes().size() && allScenes.size() < totalScenes; sIdx++) {
                    RawScenePlan sp = batchResp.scenes().get(sIdx);
                    String currLoc = safeText(sp.location(), currentLocation);
                    Set<String> currCast = normalizeCast(sp.presentCharacters());
                    boolean anchor = (sIdx == 0 && isNewLocation)
                            || shouldAutoAnchor(nextSceneNumber, prevSceneLocation, currLoc, prevSceneCast, currCast, sp.freshAnchor());
                    ScenePlan normalized = new ScenePlan(
                            nextSceneNumber,
                            SCENE_DURATION_SECONDS,
                            safeText(sp.actionSummary(), "Scene " + nextSceneNumber),
                            safeText(sp.magicHourPrompt(), idea),
                            safeText(sp.cameraMovement(), "Smooth cinematic tracking shot"),
                            anchor
                    );
                    allScenes.add(normalized);

                    String spoken = extractSpokenLine(normalized.magicHourPrompt());
                    completedScenesLog.append("- Scene ").append(nextSceneNumber)
                            .append(": ").append(normalized.actionSummary());
                    if (!spoken.isBlank()) {
                        completedScenesLog.append(" | Spoken: \"").append(spoken).append("\"");
                    }
                    completedScenesLog.append("\n");

                    if (!currLoc.isBlank()) prevSceneLocation = currLoc;
                    if (!currCast.isEmpty()) prevSceneCast = currCast;
                    nextSceneNumber++;
                }
            }

            previousLocation = currentLocation;
        }

        return new StoryboardResponse(
                safeText(blueprint.title(), "AI Storyboard"),
                safeText(blueprint.characterBible(), ""),
                safeText(blueprint.visualStyle(), style),
                allScenes
        );
    }

    private LabeledImage parseDataUrl(String label, String rawDataUrl) {
        if (rawDataUrl == null || rawDataUrl.isBlank()) {
            return null;
        }
        String trimmed = rawDataUrl.trim();
        String mediaType = "image/jpeg";
        String base64 = trimmed;

        if (trimmed.startsWith("data:")) {
            int commaIdx = trimmed.indexOf(',');
            if (commaIdx < 0) return null;
            String header = trimmed.substring(5, commaIdx);
            int semiIdx = header.indexOf(';');
            String parsedType = (semiIdx >= 0 ? header.substring(0, semiIdx) : header).trim().toLowerCase();
            if ("image/jpg".equals(parsedType)) {
                parsedType = "image/jpeg";
            }
            if (parsedType.equals("image/jpeg") || parsedType.equals("image/png")
                    || parsedType.equals("image/webp") || parsedType.equals("image/gif")) {
                mediaType = parsedType;
            }
            base64 = trimmed.substring(commaIdx + 1);
        }

        base64 = base64.replaceAll("\\s+", "");
        if (base64.isEmpty()) {
            return null;
        }
        return new LabeledImage(label, mediaType, base64);
    }

    private List<ChapterPlan> buildFallbackChapters(int totalScenes, String idea) {
        List<ChapterPlan> list = new ArrayList<>();
        int chapterNum = 1;
        for (int start = 1; start <= totalScenes; start += BATCH_SIZE) {
            int end = Math.min(totalScenes, start + BATCH_SIZE - 1);
            list.add(new ChapterPlan(chapterNum, start, end, "Primary setting", chapterNum > 1,
                    "Part " + chapterNum + " progression of: " + truncate(idea, 400)));
            chapterNum++;
        }
        return list;
    }

    private StoryboardResponse normalizeStoryboard(RawStoryboard parsed, int expectedScenes, boolean isDynamic) {
        List<ScenePlan> normalized = new ArrayList<>();
        String prevLoc = "";
        Set<String> prevCast = Set.of();
        int maxAllowed = isDynamic ? MAX_DYNAMIC_SCENES : expectedScenes;

        if (parsed.scenes() != null) {
            int idx = 1;
            for (RawScenePlan sp : parsed.scenes()) {
                if (idx > maxAllowed) break;
                String currLoc = safeText(sp.location(), "");
                Set<String> currCast = normalizeCast(sp.presentCharacters());
                boolean anchor = shouldAutoAnchor(idx, prevLoc, currLoc, prevCast, currCast, sp.freshAnchor());
                normalized.add(new ScenePlan(
                        idx,
                        SCENE_DURATION_SECONDS,
                        safeText(sp.actionSummary(), "Scene " + idx),
                        safeText(sp.magicHourPrompt(), ""),
                        safeText(sp.cameraMovement(), "Cinematic shot"),
                        anchor
                ));
                if (!currLoc.isBlank()) prevLoc = currLoc;
                if (!currCast.isEmpty()) prevCast = currCast;
                idx++;
            }
        }
        return new StoryboardResponse(
                safeText(parsed.title(), "AI Video Storyboard"),
                safeText(parsed.characterBible(), ""),
                safeText(parsed.visualStyle(), ""),
                normalized
        );
    }

    private Set<String> normalizeCast(List<String> cast) {
        Set<String> set = new HashSet<>();
        if (cast != null) {
            for (String c : cast) {
                if (c != null && !c.isBlank()) {
                    set.add(c.trim().toLowerCase());
                }
            }
        }
        return set;
    }

    private boolean shouldAutoAnchor(
            int sceneNumber,
            String prevLoc, String currLoc,
            Set<String> prevCast, Set<String> currCast,
            Boolean claudeFreshAnchor) {
        if (sceneNumber == 1 || Boolean.TRUE.equals(claudeFreshAnchor)) {
            return true;
        }
        boolean locationChanged = !prevLoc.isBlank() && !currLoc.isBlank() && !isSameLocation(prevLoc, currLoc);
        boolean castChanged = !prevCast.isEmpty() && !currCast.isEmpty() && !prevCast.equals(currCast);
        return locationChanged || castChanged;
    }

    private String extractSpokenLine(String prompt) {
        if (prompt == null || prompt.isBlank()) {
            return "";
        }
        int colonQuote = prompt.indexOf(": \"");
        int firstQuote = (colonQuote >= 0) ? (colonQuote + 2) : prompt.indexOf('"');
        if (firstQuote >= 0) {
            int secondQuote = prompt.indexOf('"', firstQuote + 1);
            if (secondQuote > firstQuote + 1) {
                return prompt.substring(firstQuote + 1, secondQuote).trim();
            }
        }
        return "";
    }

    private String callClaudeForJson(
            String systemPrompt,
            String userPrompt,
            int requestedScenes,
            String idea,
            List<LabeledImage> referenceImages) throws Exception {

        Object messageContent;
        if (referenceImages != null && !referenceImages.isEmpty()) {
            List contentBlocks = new ArrayList();
            for (LabeledImage img : referenceImages) {
                contentBlocks.add(Map.of(
                        "type", "text",
                        "text", "[" + img.label() + "]"
                ));
                contentBlocks.add(Map.of(
                        "type", "image",
                        "source", Map.of(
                                "type", "base64",
                                "media_type", img.mediaType(),
                                "data", img.base64Data()
                        )
                ));
            }
            contentBlocks.add(Map.of(
                    "type", "text",
                    "text", userPrompt
            ));
            messageContent = contentBlocks;
        } else {
            messageContent = userPrompt;
        }

        Map<String, Object> body = Map.of(
                "model", model,
                "max_tokens", 64000,
                "stream", true,
                "thinking", Map.of("type", "adaptive"),
                "output_config", Map.of("effort", "high"),
                "system", List.of(Map.of(
                        "type", "text",
                        "text", systemPrompt,
                        "cache_control", Map.of("type", "ephemeral")
                )),
                "messages", List.of(Map.of(
                        "role", "user",
                        "content", messageContent
                ))
        );

        long startTime = System.currentTimeMillis();
        String jsonBody = objectMapper.writeValueAsString(body);

        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(apiUrl))
                .timeout(Duration.ofSeconds(120))
                .header("x-api-key", apiKey)
                .header("anthropic-version", "2023-06-01")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();

        try {
            HttpResponse<InputStream> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofInputStream());
            int httpStatus = response.statusCode();

            if (httpStatus >= 400) {
                String errorBody;
                try (InputStream errStream = response.body()) {
                    errorBody = new String(errStream.readAllBytes(), StandardCharsets.UTF_8);
                }
                long durationMs = System.currentTimeMillis() - startTime;
                logClaudeTrace("", model, httpStatus, durationMs, "http_error",
                        requestedScenes, 0, 0, 0, 0, null, errorBody);
                log.error("CLAUDE_HTTP_ERROR status={} durationMs={} responseBody={}",
                        httpStatus, durationMs, truncate(errorBody, MAX_LOG_LENGTH));
                throw new RuntimeException("Claude API error (" + httpStatus + "): " + truncate(errorBody, 500));
            }

            String claudeMsgId = "";
            String responseModel = model;
            String stopReason = "unknown";
            int inputTokens = 0;
            int outputTokens = 0;
            int cacheWriteTokens = 0;
            int cacheReadTokens = 0;
            StringBuilder textBuilder = new StringBuilder();

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) continue;
                    String data = line.substring(5).trim();
                    if (data.isEmpty() || "[DONE]".equals(data)) continue;

                    JsonNode event = objectMapper.readTree(data);
                    String type = event.path("type").asText("");

                    switch (type) {
                        case "message_start" -> {
                            JsonNode msg = event.path("message");
                            claudeMsgId = msg.path("id").asText("");
                            responseModel = msg.path("model").asText(model);
                            JsonNode usage = msg.path("usage");
                            inputTokens = usage.path("input_tokens").asInt(0);
                            cacheWriteTokens = usage.path("cache_creation_input_tokens").asInt(0);
                            cacheReadTokens = usage.path("cache_read_input_tokens").asInt(0);
                        }
                        case "content_block_delta" -> {
                            JsonNode delta = event.path("delta");
                            if ("text_delta".equals(delta.path("type").asText(""))) {
                                textBuilder.append(delta.path("text").asText(""));
                            }
                        }
                        case "message_delta" -> {
                            stopReason = event.path("delta").path("stop_reason").asText(stopReason);
                            outputTokens = event.path("usage").path("output_tokens").asInt(outputTokens);
                        }
                        case "error" -> {
                            String errMsg = event.path("error").path("message").asText("Unknown stream error");
                            throw new RuntimeException("Claude stream error: " + errMsg);
                        }
                        default -> { /* ping, thinking_delta, content_block_start/stop ignore */ }
                    }
                }
            }

            long durationMs = System.currentTimeMillis() - startTime;
            String rawText = textBuilder.toString().trim();

            logClaudeTrace(
                    claudeMsgId, responseModel, httpStatus, durationMs, stopReason,
                    requestedScenes, inputTokens, outputTokens, cacheWriteTokens, cacheReadTokens,
                    rawText, null
            );

            if ("refusal".equals(stopReason)) {
                throw new IllegalArgumentException(
                        "Prompt violates content policy. Please tone down abusive language or copyrighted characters."
                );
            }
            if ("max_tokens".equals(stopReason)) {
                throw new RuntimeException(
                        "Storyboard output was too long and got cut off. Try fewer scenes."
                );
            }

            String cleanedJson = extractJson(rawText);
            if (cleanedJson.isBlank()) {
                log.error("CLAUDE_INVALID_JSON stopReason={} msgId={} rawText={}",
                        stopReason, claudeMsgId, truncate(rawText, MAX_LOG_LENGTH));
                throw new IllegalArgumentException(
                        "AI could not generate a valid storyboard for this prompt. Please rephrase and try again."
                );
            }
            return cleanedJson;

        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("VideoDirectorAgent failed for idea: {}", truncate(idea, 500), ex);
            throw new RuntimeException("Failed to generate storyboard: " + ex.getMessage(), ex);
        }
    }

    private String extractJson(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return "";
        }
        String text = rawText.trim();
        if (text.startsWith("```")) {
            text = text.replaceAll("^```(?:json)?\\s*", "")
                    .replaceAll("\\s*```$", "")
                    .trim();
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return text.substring(start, end + 1);
        }
        return "";
    }

    private void logClaudeTrace(
            String msgId, String modelName, int httpStatus, long durationMs, String stopReason,
            int requestedScenes, int inputTokens, int outputTokens, int cacheWriteTokens, int cacheReadTokens,
            String rawText, String errorBody) {

        List<String> mdcKeys = List.of(
                "claude_msg_id", "claude_model", "claude_http_status", "claude_duration_ms",
                "claude_stop_reason", "claude_requested_scenes", "claude_input_tokens",
                "claude_output_tokens", "claude_cache_write_tokens", "claude_cache_read_tokens",
                "claude_raw_text", "claude_error_body"
        );

        try {
            MDC.put("claude_msg_id", msgId);
            MDC.put("claude_model", modelName);
            MDC.put("claude_http_status", String.valueOf(httpStatus));
            MDC.put("claude_duration_ms", String.valueOf(durationMs));
            MDC.put("claude_stop_reason", stopReason);
            MDC.put("claude_requested_scenes", String.valueOf(requestedScenes));
            MDC.put("claude_input_tokens", String.valueOf(inputTokens));
            MDC.put("claude_output_tokens", String.valueOf(outputTokens));
            MDC.put("claude_cache_write_tokens", String.valueOf(cacheWriteTokens));
            MDC.put("claude_cache_read_tokens", String.valueOf(cacheReadTokens));

            if (rawText != null) {
                MDC.put("claude_raw_text", truncate(rawText, MAX_LOG_LENGTH));
            }
            if (errorBody != null) {
                MDC.put("claude_error_body", truncate(errorBody, MAX_LOG_LENGTH));
            }

            boolean isIssue = errorBody != null
                    || httpStatus >= 400
                    || "refusal".equals(stopReason)
                    || "max_tokens".equals(stopReason)
                    || "empty_body".equals(stopReason);

            if (isIssue) {
                log.warn("CLAUDE_API_TRACE msgId={} model={} status={} stop_reason={} duration={}ms in={} out={} cache_write={} cache_read={}",
                        msgId, modelName, httpStatus, stopReason, durationMs, inputTokens, outputTokens, cacheWriteTokens, cacheReadTokens);
            } else {
                log.info("CLAUDE_API_TRACE msgId={} model={} status={} stop_reason={} duration={}ms in={} out={} cache_write={} cache_read={}",
                        msgId, modelName, httpStatus, stopReason, durationMs, inputTokens, outputTokens, cacheWriteTokens, cacheReadTokens);
            }
        } finally {
            mdcKeys.forEach(MDC::remove);
        }
    }

    private boolean isSameLocation(String prevLoc, String currLoc) {
        if (prevLoc == null || prevLoc.isBlank() || currLoc == null || currLoc.isBlank()) {
            return false;
        }
        String p = prevLoc.toLowerCase();
        String c = currLoc.toLowerCase();
        if (c.contains("same ") || p.equals(c)) {
            return true;
        }
        String[] words = p.replaceAll("[^a-z0-9 ]", "").split("\\s+");
        int matches = 0;
        for (String w : words) {
            if (w.length() > 3 && c.contains(w)) {
                matches++;
            }
        }
        return matches >= 2;
    }

    private String safeText(String val, String fallback) {
        return (val != null && !val.isBlank()) ? val.trim() : fallback;
    }

    private String truncate(String value, int maxLen) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLen ? value : value.substring(0, maxLen) + "...[truncated]";
    }
}