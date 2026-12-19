"use client";

import { useState } from "react";
import {
  Sparkles,
  Plus,
  Trash2,
  UserPlus,
  Film,
  Loader2,
  Clock,
  Link2,
  Anchor,
  AlertTriangle,
  Coins,
  ImagePlus,
  X,
} from "lucide-react";
import { api, CharacterInput, ScenePlan, StoryboardResponse } from "@/lib/api";

const DURATION_OPTIONS = [
  { seconds: 15, label: "15s", scenes: 3, hint: "Short Reel" },
  { seconds: 30, label: "30s", scenes: 6, hint: "Full Short" },
  { seconds: 60, label: "1 min", scenes: 12, hint: "Story Clip" },
  { seconds: 120, label: "2 min", scenes: 24, hint: "Mini Episode" },
  { seconds: 180, label: "3 min", scenes: 36, hint: "Full Episode" },
  { seconds: 300, label: "5 min", scenes: 60, hint: "Long Story" },
] as const;

const MAX_DYNAMIC_SCENES = 15;
const WORDS_PER_SCENE_ESTIMATE = 12;

type SceneMode = "DYNAMIC" | "FIXED";

interface Props {
  onGenerateFullVideo: (
    scenes: ScenePlan[],
    title: string,
    targetDurationSeconds: number,
    startImage?: string
  ) => Promise<void> | void;
  isGeneratingVideo?: boolean;
  estimateCost?: (durationSeconds: number, sceneCount: number) => number;
  availableCredits?: number;
}

/**
 * Compresses an uploaded image client-side to max 1024px JPEG (~80-150KB)
 * so multiple character/location reference images upload fast and never hit HTTP limits.
 */
async function compressImageToDataUrl(file: File, maxDim = 1024, quality = 0.82): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onerror = () => reject(new Error("Failed to read image file"));
    reader.onload = () => {
      const img = new Image();
      img.onerror = () => reject(new Error("Invalid image file"));
      img.onload = () => {
        let { width, height } = img;
        if (width > maxDim || height > maxDim) {
          if (width >= height) {
            height = Math.round((height * maxDim) / width);
            width = maxDim;
          } else {
            width = Math.round((width * maxDim) / height);
            height = maxDim;
          }
        }
        const canvas = document.createElement("canvas");
        canvas.width = width;
        canvas.height = height;
        const ctx = canvas.getContext("2d");
        if (!ctx) {
          resolve(reader.result as string);
          return;
        }
        ctx.drawImage(img, 0, 0, width, height);
        resolve(canvas.toDataURL("image/jpeg", quality));
      };
      img.src = reader.result as string;
    };
    reader.readAsDataURL(file);
  });
}

export default function DirectorModePanel({
  onGenerateFullVideo,
  isGeneratingVideo,
  estimateCost,
  availableCredits,
}: Props) {
  const [idea, setIdea] = useState("");
  const [style, setStyle] = useState("");
  const [sceneMode, setSceneMode] = useState<SceneMode>("DYNAMIC");
  const [targetDurationSeconds, setTargetDurationSeconds] = useState<number>(30);
  const [startImage, setStartImage] = useState<string | null>(null);
  const [characters, setCharacters] = useState<CharacterInput[]>([]);

  const [planning, setPlanning] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [storyboard, setStoryboard] = useState<StoryboardResponse | null>(null);

  const selectedDurationOption =
    DURATION_OPTIONS.find((opt) => opt.seconds === targetDurationSeconds) ?? DURATION_OPTIONS[0];

  // Dynamic mode live estimate (based on word count)
  const wordCount = idea.trim() ? idea.trim().split(/\s+/).length : 0;
  const estimatedDynamicScenes =
    wordCount > 0
      ? Math.min(MAX_DYNAMIC_SCENES, Math.max(1, Math.ceil(wordCount / WORDS_PER_SCENE_ESTIMATE)))
      : 0;
  const estimatedDynamicSeconds = estimatedDynamicScenes * 5;
  const estimatedDynamicCost =
    estimatedDynamicScenes > 0 && estimateCost
      ? estimateCost(estimatedDynamicSeconds, estimatedDynamicScenes)
      : null;

  const minSingleClipCost = estimateCost ? estimateCost(5, 1) : null;
  const cannotAffordEvenOneClip =
    minSingleClipCost !== null &&
    typeof availableCredits === "number" &&
    availableCredits < minSingleClipCost;

  const dynamicEstimateExceedsCredits =
    estimatedDynamicCost !== null &&
    typeof availableCredits === "number" &&
    availableCredits < estimatedDynamicCost;

  // Fixed mode exact upfront cost
  const fixedCost = estimateCost
    ? estimateCost(targetDurationSeconds, selectedDurationOption.scenes)
    : null;
  const fixedInsufficientCredits =
    fixedCost !== null &&
    typeof availableCredits === "number" &&
    availableCredits < fixedCost;

  // Post-storyboard exact actual cost (source of truth for both modes)
  const storyboardDurationSeconds = storyboard
    ? storyboard.scenes.reduce((sum, s) => sum + (s.durationSeconds || 5), 0)
    : sceneMode === "FIXED"
    ? targetDurationSeconds
    : estimatedDynamicSeconds;

  const storyboardCost =
    storyboard && estimateCost
      ? estimateCost(storyboardDurationSeconds, storyboard.scenes.length)
      : null;

  const insufficientStoryboardCredits =
    storyboardCost !== null &&
    typeof availableCredits === "number" &&
    availableCredits < storyboardCost;

  const planBlockedByCredits =
    sceneMode === "FIXED" ? fixedInsufficientCredits : cannotAffordEvenOneClip;

  const formatDuration = (secs: number) => {
    if (secs >= 60) {
      const mins = Math.floor(secs / 60);
      const rem = secs % 60;
      return rem > 0 ? `${mins}m ${rem}s` : `${mins} min`;
    }
    return `${secs}s`;
  };

  const handleSceneModeChange = (nextMode: SceneMode) => {
    if (nextMode === sceneMode) return;
    setSceneMode(nextMode);
    setStoryboard(null);
    setError(null);
  };

  const handleFixedDurationChange = (seconds: number) => {
    setTargetDurationSeconds(seconds);
    setStoryboard(null);
    setError(null);
  };

  const handleStartImageUpload = async (file: File | undefined) => {
    if (!file) return;
    setError(null);
    try {
      const compressed = await compressImageToDataUrl(file);
      setStartImage(compressed);
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : "Failed to load start image");
    }
  };

  const addCharacter = () => {
    setCharacters((prev) => [...prev, { name: "", description: "", referenceImage: undefined }]);
  };

  const updateCharacter = (idx: number, field: keyof CharacterInput, value: string | undefined) => {
    setCharacters((prev) =>
      prev.map((c, i) => (i === idx ? { ...c, [field]: value } : c))
    );
  };

  const handleCharacterImageUpload = async (idx: number, file: File | undefined) => {
    if (!file) return;
    setError(null);
    try {
      const compressed = await compressImageToDataUrl(file);
      updateCharacter(idx, "referenceImage", compressed);
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : "Failed to load character photo");
    }
  };

  const removeCharacter = (idx: number) => {
    setCharacters((prev) => prev.filter((_, i) => i !== idx));
  };

  const handlePlan = async () => {
    if (!idea.trim() || planBlockedByCredits) return;
    setError(null);
    setPlanning(true);
    try {
      const validChars = characters.filter(
        (c) => c.name.trim() && (c.description.trim() || c.referenceImage)
      );
      const res = await api.planDirectorStoryboard({
        idea: idea.trim(),
        targetDurationSeconds:
          sceneMode === "FIXED"
            ? targetDurationSeconds
            : Math.max(15, estimatedDynamicSeconds),
        sceneMode,
        style,
        characters: validChars,
        startImage: startImage || undefined,
      });
      setStoryboard(res);
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : "Failed to plan scenes");
    } finally {
      setPlanning(false);
    }
  };

  const updateScenePrompt = (sceneNumber: number, newPrompt: string) => {
    if (!storyboard) return;
    setStoryboard({
      ...storyboard,
      scenes: storyboard.scenes.map((s) =>
        s.sceneNumber === sceneNumber ? { ...s, magicHourPrompt: newPrompt } : s
      ),
    });
  };

  return (
    <div className="p-6 rounded-3xl bg-surface/90 border border-white/10 space-y-6">
      <div className="flex items-center justify-between gap-2.5">
        <div className="flex items-center gap-2.5">
          <Sparkles className="w-5 h-5 text-cyan-400"/>
          <h2 className="text-lg font-bold text-white">AI Video Director</h2>
        </div>
        <span className="text-[11px] px-2.5 py-1 rounded-full bg-cyan-500/15 text-cyan-300 border border-cyan-500/30 font-semibold">
          5s Per-Scene I2V Lock
        </span>
      </div>

      {error && (
        <div className="p-3 rounded-xl bg-rose-500/15 border border-rose-500/40 text-rose-300 text-sm">
          {error}
        </div>
      )}

      {/* 1. Idea / Script Input */}
      <div className="space-y-2">
        <div className="flex items-center justify-between">
          <label className="text-xs font-semibold uppercase tracking-wider text-slate-400">
            Your Video Idea / Script
          </label>
          {wordCount > 0 && (
            <span className="text-[11px] text-slate-400">{wordCount} words</span>
          )}
        </div>
        <textarea
          rows={4}
          value={idea}
          onChange={(e) => setIdea(e.target.value)}
          placeholder="Paste your full dialogue script or describe your idea..."
          className="w-full p-3.5 rounded-xl bg-card border border-white/10 text-white placeholder-slate-500 focus:outline-none focus:border-cyan-400"
        />
      </div>

      {/* 1B. Optional Start / Location Reference Image (Claude Vision + Scene 1 I2V) */}
      <div className="space-y-2">
        <div className="flex items-center justify-between">
          <label className="text-xs font-semibold uppercase tracking-wider text-slate-400 flex items-center gap-1.5">
            <ImagePlus className="w-3.5 h-3.5 text-cyan-400"/>
            Start / Location Image (Optional)
          </label>
          <span className="text-[10px] text-slate-500">
            Locks real places (e.g. Kedarnath) as Scene 1 I2V
          </span>
        </div>

        {startImage ? (
          <div className="flex items-center gap-3 p-2.5 rounded-xl bg-card border border-cyan-500/30">
            <img
              src={startImage}
              alt="Start reference"
              className="w-16 h-16 rounded-lg object-cover border border-white/10 shrink-0"
            />
            <div className="min-w-0 flex-1">
              <div className="text-xs font-semibold text-cyan-200">
                Start Frame &amp; Visual Lock Active
              </div>
              <p className="text-[11px] text-slate-400 mt-0.5">
                Claude will match this location &amp; lighting, and Scene 1 will animate directly from this image.
              </p>
            </div>
            <button
              type="button"
              onClick={() => setStartImage(null)}
              className="p-1.5 rounded-lg text-rose-400 hover:bg-rose-500/15 shrink-0"
              title="Remove start image"
            >
              <X className="w-4 h-4"/>
            </button>
          </div>
        ) : (
          <label className="flex items-center justify-center gap-2 px-3 py-2.5 rounded-xl bg-card/70 border border-dashed border-white/15 hover:border-cyan-400/50 text-xs text-slate-300 cursor-pointer transition-colors">
            <ImagePlus className="w-4 h-4 text-cyan-400"/>
            <span>Upload Location / Starting Frame Photo (JPG, PNG, WebP)</span>
            <input
              type="file"
              accept="image/*"
              className="hidden"
              onChange={(e) => {
                handleStartImageUpload(e.target.files?.[0]);
                e.target.value = "";
              }}
            />
          </label>
        )}
      </div>

      {/* 2. Style & Scene Mode */}
      <div className="space-y-4">
        <div>
          <label className="block text-xs font-semibold uppercase tracking-wider text-slate-400 mb-1.5">
            Visual Style
          </label>
          <select
            value={style}
            onChange={(e) => setStyle(e.target.value)}
            className="w-full p-2.5 rounded-xl bg-card border border-white/10 text-white focus:outline-none focus:border-cyan-400"
          >
            <option value="">Auto (Match Idea / Reference Image)</option>
            <option>Cinematic 3D Animation</option>
            <option>Pixar Style 3D</option>
            <option>Realistic Cinematic Film</option>
            <option>Anime</option>
            <option>Cyberpunk Neon</option>
          </select>
        </div>

        {/* Scene Pacing Mode Toggle */}
        <div className="space-y-2.5">
          <label className="text-xs font-semibold uppercase tracking-wider text-slate-400 flex items-center gap-1.5">
            <Clock className="w-3.5 h-3.5 text-cyan-400"/>
            Scene Mode
          </label>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
            {/* Option A: Dynamic Scenes */}
            <button
              type="button"
              onClick={() => handleSceneModeChange("DYNAMIC")}
              className={`p-3 rounded-xl border text-left transition-all ${
                sceneMode === "DYNAMIC"
                  ? "bg-cyan-500/15 border-cyan-400 shadow-sm shadow-cyan-500/15"
                  : "bg-card border-white/10 hover:border-white/25"
              }`}
            >
              <div className="flex items-center justify-between gap-2">
                <span
                  className={`text-xs font-bold ${
                    sceneMode === "DYNAMIC" ? "text-cyan-200" : "text-white"
                  }`}
                >
                  Dynamic Scenes (Full Script)
                </span>
                {sceneMode === "DYNAMIC" && (
                  <span className="text-[10px] px-2 py-0.5 rounded-full bg-cyan-500/25 text-cyan-200 font-semibold">
                    Active
                  </span>
                )}
              </div>
              <p className="text-[11px] text-slate-400 mt-1 leading-relaxed">
                Preserves all your dialogues verbatim. Scene count and credits adjust automatically based on script length.
              </p>
            </button>

            {/* Option B: Fixed Duration */}
            <button
              type="button"
              onClick={() => handleSceneModeChange("FIXED")}
              className={`p-3 rounded-xl border text-left transition-all ${
                sceneMode === "FIXED"
                  ? "bg-violet-500/15 border-violet-400 shadow-sm shadow-violet-500/15"
                  : "bg-card border-white/10 hover:border-white/25"
              }`}
            >
              <div className="flex items-center justify-between gap-2">
                <span
                  className={`text-xs font-bold ${
                    sceneMode === "FIXED" ? "text-violet-200" : "text-white"
                  }`}
                >
                  Fixed Duration
                </span>
                {sceneMode === "FIXED" && (
                  <span className="text-[10px] px-2 py-0.5 rounded-full bg-violet-500/25 text-violet-200 font-semibold">
                    Active
                  </span>
                )}
              </div>
              <p className="text-[11px] text-slate-400 mt-1 leading-relaxed">
                Choose an exact video length (15s – 5 min) with a fixed credit cost upfront.
              </p>
            </button>
          </div>

          {/* DYNAMIC MODE: Live Estimated Credits Box */}
          {sceneMode === "DYNAMIC" ? (
            <div className="space-y-2">
              <div className="p-3.5 rounded-xl bg-card border border-white/10 space-y-2">
                <div className="flex items-center justify-between gap-2 text-xs">
                  <div>
                    <div className="text-slate-400 flex items-center gap-1.5">
                      <Coins className="w-3.5 h-3.5 text-amber-400"/>
                      <span>
                        Estimated Dynamic Cost{" "}
                        {estimatedDynamicScenes > 0
                          ? `(~${estimatedDynamicScenes} scenes • ~${formatDuration(estimatedDynamicSeconds)})`
                          : `(up to ${MAX_DYNAMIC_SCENES} scenes)`}
                      </span>
                    </div>
                    <div className="text-sm font-extrabold text-cyan-300 mt-0.5">
                      {estimatedDynamicCost !== null
                        ? `~${estimatedDynamicCost} Credits`
                        : "Enter script to estimate"}
                    </div>
                  </div>

                  {estimatedDynamicCost !== null && typeof availableCredits === "number" && (
                    <div className="text-right shrink-0">
                      <div className="text-[11px] text-slate-400">Est. Remaining</div>
                      <div
                        className={`text-xs font-bold mt-0.5 ${
                          availableCredits >= estimatedDynamicCost
                            ? "text-emerald-400"
                            : "text-amber-400"
                        }`}
                      >
                        {availableCredits - estimatedDynamicCost} Credits
                      </div>
                    </div>
                  )}
                </div>

                <p className="text-[11px] text-slate-400">
                  Long dialogues are split across consecutive 5s clips (10–14 words/clip) without cutting your words. Exact credits are locked and checked once the storyboard is generated.
                </p>
              </div>

              {cannotAffordEvenOneClip && minSingleClipCost !== null && typeof availableCredits === "number" ? (
                <p className="text-xs text-rose-400">
                  You need at least {minSingleClipCost} credits (you have {availableCredits}) to generate even a 5s clip.
                </p>
              ) : dynamicEstimateExceedsCredits && estimatedDynamicCost !== null && typeof availableCredits === "number" ? (
                <div className="flex items-start gap-2 p-2.5 rounded-xl bg-amber-500/10 border border-amber-500/30 text-amber-300 text-[11px]">
                  <AlertTriangle className="w-3.5 h-3.5 shrink-0 mt-0.5 text-amber-400"/>
                  <span>
                    Estimated cost (~{estimatedDynamicCost} credits) exceeds your balance ({availableCredits} credits). You can still preview the storyboard, or shorten your script / switch to a lower Fixed Duration.
                  </span>
                </div>
              ) : null}
            </div>
          ) : (
            /* FIXED MODE: Duration Picker + Exact Upfront Credits Box + Trim Warning */
            <div className="space-y-2.5 pt-1">
              <div className="flex items-center justify-between">
                <span className="text-xs font-semibold text-slate-300">
                  Video Duration ({selectedDurationOption.label})
                </span>
                <span className="text-[11px] text-slate-400">
                  {selectedDurationOption.scenes} scenes × 5s each
                </span>
              </div>

              <div className="grid grid-cols-3 sm:grid-cols-6 gap-1.5">
                {DURATION_OPTIONS.map((opt) => (
                  <button
                    key={opt.seconds}
                    type="button"
                    onClick={() => handleFixedDurationChange(opt.seconds)}
                    className={`py-2 px-1.5 rounded-xl border text-center transition-all ${
                      targetDurationSeconds === opt.seconds
                        ? "bg-cyan-500/20 border-cyan-400 text-cyan-200 shadow-sm shadow-cyan-500/20"
                        : "bg-card border-white/10 text-slate-400 hover:text-white"
                    }`}
                  >
                    <div className="text-xs font-bold">{opt.label}</div>
                    <div className="text-[10px] opacity-75">{opt.scenes} clips</div>
                  </button>
                ))}
              </div>

              {fixedCost !== null && (
                <div className="p-3.5 rounded-xl bg-card border border-white/10 flex items-center justify-between text-xs">
                  <div>
                    <div className="text-slate-400 flex items-center gap-1.5">
                      <Coins className="w-3.5 h-3.5 text-amber-400"/>
                      <span>
                        Fixed Cost ({selectedDurationOption.label} • {selectedDurationOption.scenes} scenes)
                      </span>
                    </div>
                    <div className="text-sm font-extrabold text-white mt-0.5">
                      {fixedCost} Credits
                    </div>
                  </div>
                  {typeof availableCredits === "number" && (
                    <div className="text-right shrink-0">
                      <div className="text-[11px] text-slate-400">Remaining After</div>
                      <div
                        className={`text-xs font-bold mt-0.5 ${
                          availableCredits >= fixedCost ? "text-emerald-400" : "text-rose-400"
                        }`}
                      >
                        {availableCredits - fixedCost} Credits
                      </div>
                    </div>
                  )}
                </div>
              )}

              {fixedInsufficientCredits && fixedCost !== null && typeof availableCredits === "number" && (
                <p className="text-xs text-rose-400">
                  You need {fixedCost - availableCredits} more credits for a fixed {selectedDurationOption.label} video ({fixedCost} credits required, {availableCredits} available).
                </p>
              )}

              <div className="flex items-start gap-2 p-2.5 rounded-xl bg-amber-500/10 border border-amber-500/30 text-amber-300 text-[11px]">
                <AlertTriangle className="w-3.5 h-3.5 shrink-0 mt-0.5 text-amber-400"/>
                <span>
                  Note: Long dialogues may be shortened or trimmed to fit within the selected {selectedDurationOption.label} duration. Switch to{" "}
                  <button
                    type="button"
                    onClick={() => handleSceneModeChange("DYNAMIC")}
                    className="underline font-semibold hover:text-amber-200"
                  >
                    Dynamic Scenes
                  </button>{" "}
                  to keep every line intact.
                </span>
              </div>

              {targetDurationSeconds >= 60 && (
                <p className="text-[11px] text-slate-400">
                  Auto-batched Master Blueprint + {Math.ceil(selectedDurationOption.scenes / 6)} chapter batches with anti-drift I2V chaining.
                </p>
              )}
            </div>
          )}
        </div>
      </div>

      {/* 3. Custom Characters Section (Supports Multiple Characters + Per-Character Photo Upload) */}
      <div className="space-y-3 pt-2 border-t border-white/10">
        <div className="flex items-center justify-between">
          <div>
            <span className="text-xs font-semibold uppercase tracking-wider text-slate-400 flex items-center gap-1.5">
              <UserPlus className="w-4 h-4 text-violet-400"/>
              Custom Characters (Optional)
            </span>
            <p className="text-[10px] text-slate-500 mt-0.5">
              Add multiple characters and upload a reference photo for each — Claude locks every look automatically.
            </p>
          </div>
          <button
            type="button"
            onClick={addCharacter}
            className="px-3 py-1.5 rounded-lg text-xs font-semibold bg-violet-600/20 text-violet-300 border border-violet-500/30 hover:bg-violet-600/30 flex items-center gap-1 shrink-0"
          >
            <Plus className="w-3.5 h-3.5"/> Add Character
          </button>
        </div>

        {characters.map((char, idx) => (
          <div key={idx} className="p-3 rounded-xl bg-card/70 border border-white/10 space-y-2.5">
            <div className="grid grid-cols-1 sm:grid-cols-12 gap-2.5">
              <input
                type="text"
                value={char.name}
                onChange={(e) => updateCharacter(idx, "name", e.target.value)}
                placeholder="Name (e.g. Chintu)"
                className="sm:col-span-4 px-3 py-2 rounded-lg bg-slate-900/80 border border-white/10 text-sm text-white placeholder-slate-500"
              />
              <input
                type="text"
                value={char.description}
                onChange={(e) => updateCharacter(idx, "description", e.target.value)}
                placeholder={
                  char.referenceImage
                    ? "Optional notes (Claude will read look from photo)"
                    : "Look & outfit (e.g. 22yo Indian boy, curly hair, yellow hoodie)"
                }
                className="sm:col-span-7 px-3 py-2 rounded-lg bg-slate-900/80 border border-white/10 text-sm text-white placeholder-slate-500"
              />
              <button
                type="button"
                onClick={() => removeCharacter(idx)}
                className="sm:col-span-1 flex items-center justify-center rounded-lg text-rose-400 hover:bg-rose-500/15 py-2"
                title="Remove character"
              >
                <Trash2 className="w-4 h-4"/>
              </button>
            </div>

            {/* Per-Character Reference Photo Upload */}
            <div className="flex items-center justify-between gap-2.5">
              {char.referenceImage ? (
                <div className="flex items-center gap-2.5 flex-1 p-1.5 rounded-lg bg-slate-900/70 border border-violet-500/30">
                  <img
                    src={char.referenceImage}
                    alt={char.name || `Character ${idx + 1}`}
                    className="w-10 h-10 rounded-md object-cover border border-white/10 shrink-0"
                  />
                  <span className="text-[11px] text-violet-200 truncate flex-1">
                    Reference photo attached for {char.name.trim() || `Character ${idx + 1}`}
                  </span>
                  <button
                    type="button"
                    onClick={() => updateCharacter(idx, "referenceImage", undefined)}
                    className="p-1 rounded-md text-rose-400 hover:bg-rose-500/15"
                    title="Remove photo"
                  >
                    <X className="w-3.5 h-3.5"/>
                  </button>
                </div>
              ) : (
                <label className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg bg-slate-900/70 border border-dashed border-white/15 hover:border-violet-400/50 text-[11px] text-slate-300 cursor-pointer transition-colors">
                  <ImagePlus className="w-3.5 h-3.5 text-violet-400"/>
                  <span>Upload Character Photo (Optional)</span>
                  <input
                    type="file"
                    accept="image/*"
                    className="hidden"
                    onChange={(e) => {
                      handleCharacterImageUpload(idx, e.target.files?.[0]);
                      e.target.value = "";
                    }}
                  />
                </label>
              )}
            </div>
          </div>
        ))}
      </div>

      {/* Plan Button */}
      <button
        type="button"
        disabled={planning || !idea.trim() || planBlockedByCredits}
        onClick={handlePlan}
        className="w-full py-3 rounded-xl font-semibold text-white bg-gradient-to-r from-violet-600 to-cyan-500 hover:opacity-95 disabled:opacity-50 disabled:cursor-not-allowed flex items-center justify-center gap-2"
      >
        {planning ? <Loader2 className="w-4 h-4 animate-spin"/> : <Sparkles className="w-4 h-4"/>}
        <span>
          {planning
            ? sceneMode === "DYNAMIC"
              ? "Directing Full-Script Storyboard..."
              : targetDurationSeconds >= 60
              ? `Directing ${selectedDurationOption.label} Storyboard in Batches...`
              : "Directing Storyboard..."
            : sceneMode === "DYNAMIC"
            ? estimatedDynamicScenes > 0
              ? `Generate Dynamic Storyboard (~${estimatedDynamicScenes} Scenes)`
              : "Generate Dynamic Storyboard"
            : fixedCost !== null
            ? `Generate ${selectedDurationOption.label} Storyboard (${fixedCost} Credits)`
            : `Generate ${selectedDurationOption.label} Storyboard (${selectedDurationOption.scenes} Scenes)`}
        </span>
      </button>

      {/* 4. Editable Storyboard Preview + Exact Final Credit Lock */}
      {storyboard && (
        <div className="space-y-4 pt-5 border-t border-white/10">
          <div className="flex items-start justify-between gap-2">
            <div>
              <h3 className="text-base font-bold text-white">{storyboard.title}</h3>
              <p className="text-xs text-slate-400 mt-1">
                <span className="text-cyan-400 font-semibold">Character / Subject Lock:</span> {storyboard.characterBible}
              </p>
              {storyboard.visualStyle && (
                <p className="text-xs text-slate-400 mt-1">
                  <span className="text-violet-300 font-semibold">Visual Style:</span> {storyboard.visualStyle}
                </p>
              )}
            </div>
            <span className="text-[11px] px-2.5 py-1 rounded-lg bg-violet-500/15 text-violet-300 border border-violet-500/30 font-semibold shrink-0">
              {storyboard.scenes.length} × 5s ({formatDuration(storyboardDurationSeconds)})
            </span>
          </div>

          <div className="space-y-3 max-h-[460px] overflow-y-auto pr-1">
            {storyboard.scenes.map((scene) => {
              const isStartI2v = scene.sceneNumber === 1 && Boolean(startImage);
              const isAnchor = scene.sceneNumber === 1 || Boolean(scene.freshAnchor);
              return (
                <div key={scene.sceneNumber} className="p-4 rounded-2xl bg-card border border-white/10 space-y-2">
                  <div className="flex items-center justify-between gap-2 text-xs">
                    <div className="flex items-center gap-2">
                      <span className="font-bold text-violet-300">
                        Scene {scene.sceneNumber} • {scene.durationSeconds || 5}s
                      </span>
                      <span
                        className={`inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-semibold ${
                          isStartI2v
                            ? "bg-emerald-500/15 text-emerald-300 border border-emerald-500/30"
                            : isAnchor
                            ? "bg-violet-500/15 text-violet-300 border border-violet-500/30"
                            : "bg-cyan-500/15 text-cyan-300 border border-cyan-500/30"
                        }`}
                      >
                        {isAnchor ? <Anchor className="w-2.5 h-2.5"/> : <Link2 className="w-2.5 h-2.5"/>}
                        {isStartI2v ? "I2V Start Image" : isAnchor ? "T2V Anchor" : "I2V Chain"}
                      </span>
                    </div>
                    <span className="text-slate-400 truncate max-w-[45%]">{scene.cameraMovement}</span>
                  </div>
                  <p className="text-xs text-slate-300">{scene.actionSummary}</p>
                  <textarea
                    rows={3}
                    value={scene.magicHourPrompt}
                    onChange={(e) => updateScenePrompt(scene.sceneNumber, e.target.value)}
                    className="w-full p-2.5 rounded-xl bg-slate-950/70 border border-white/10 text-xs text-slate-200 focus:outline-none focus:border-cyan-400"
                  />
                </div>
              );
            })}
          </div>

          {storyboardCost !== null && (
            <div className="p-3.5 rounded-2xl bg-card/90 border border-white/10 flex items-center justify-between text-xs">
              <div>
                <div className="text-slate-400">
                  Final Cost ({sceneMode === "DYNAMIC" ? "Dynamic" : "Fixed"} • {storyboard.scenes.length} scenes • {formatDuration(storyboardDurationSeconds)})
                </div>
                <div className="text-base font-extrabold text-white mt-0.5">
                  {storyboardCost} Credits
                </div>
              </div>
              {typeof availableCredits === "number" && (
                <div className="text-right">
                  <div className="text-slate-400">Remaining After</div>
                  <div
                    className={`text-sm font-bold mt-0.5 ${
                      availableCredits >= storyboardCost ? "text-emerald-400" : "text-rose-400"
                    }`}
                  >
                    {availableCredits - storyboardCost} Credits
                  </div>
                </div>
              )}
            </div>
          )}

          {insufficientStoryboardCredits && storyboardCost !== null && typeof availableCredits === "number" && (
            <p className="text-xs text-rose-400">
              You need {storyboardCost - availableCredits} more credits to generate this {formatDuration(storyboardDurationSeconds)} video ({storyboardCost} credits total, {availableCredits} available).
            </p>
          )}

          <button
            type="button"
            disabled={isGeneratingVideo || insufficientStoryboardCredits}
            onClick={() =>
              onGenerateFullVideo(
                storyboard.scenes,
                storyboard.title,
                storyboardDurationSeconds,
                startImage || undefined
              )
            }
            className="w-full py-3.5 rounded-xl font-bold text-white bg-gradient-to-r from-emerald-500 to-cyan-500 hover:opacity-95 disabled:opacity-50 disabled:cursor-not-allowed flex items-center justify-center gap-2"
          >
            {isGeneratingVideo ? <Loader2 className="w-4 h-4 animate-spin"/> : <Film className="w-4 h-4"/>}
            <span>
              {isGeneratingVideo
                ? "Generating Scene-by-Scene Video..."
                : storyboardCost !== null
                ? `Generate Full ${formatDuration(storyboardDurationSeconds)} Video (${storyboardCost} Credits)`
                : "Generate Full Video"}
            </span>
          </button>
        </div>
      )}
    </div>
  );
}