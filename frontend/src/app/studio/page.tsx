"use client";

import { useEffect, useState, useCallback } from "react";
import { useRouter } from "next/navigation";
import { motion, AnimatePresence } from "framer-motion";
import {
  Sparkles,
  Download,
  RefreshCw,
  Clock,
  CheckCircle2,
  AlertCircle,
  Film,
  Volume2,
  VolumeX,
  Coins,
  Wand2,
  ExternalLink,
  Clapperboard,
  ChevronDown,
  ChevronUp,
  RotateCcw,
} from "lucide-react";
import {
  api,
  calculateVideoCredits,
  getToken,
  SavedVideo,
  ScenePlan,
  VideoGenerationJob,
  VideoScene,
} from "@/lib/api";
import DirectorModePanel from "@/components/DirectorModePanel";

const SAMPLE_PROMPTS = [
  "Perfume bottle on wet obsidian stone, slow camera orbit, drifting mist, dramatic rim lighting",
  "A futuristic neon cyberpunk street in Tokyo during rainfall, cinematic tracking shot, reflections",
  "Golden hour drone flyover of misty emerald mountain peaks above the clouds, ultra realistic",
];

const VIDEO_MODELS = [
  { id: "seedance-2.0-fast", label: "Seedance 2.0 Fast", tag: "480p + Native Audio" },
  { id: "wan-3.0", label: "Wan 3.0", tag: "480p + Native Audio" },
  { id: "minimax-h3", label: "MiniMax H3", tag: "5s Chain + Audio" },
  { id: "ltx-2.5", label: "LTX 2.5", tag: "Budget + Audio" },
  { id: "wan-2.2", label: "Wan 2.2", tag: "No Audio" },
] as const;

const isWan2Model = (m: string) => m.toLowerCase().includes("wan-2");

export default function StudioPage() {
  const router = useRouter();

  // Studio Mode Toggle: Quick Create vs AI Director
  const [studioMode, setStudioMode] = useState<"quick" | "director">("quick");

  // Form State
  const [name, setName] = useState("Cinematic AI Clip");
  const [prompt, setPrompt] = useState(SAMPLE_PROMPTS[0]);
  const [model, setModel] = useState("ltx-2.5");
  const [directorModel, setDirectorModel] = useState("seedance-2.0-fast");
  const [aspectRatio, setAspectRatio] = useState("16:9");
  const [resolution, setResolution] = useState("480p");
  const [durationUnit, setDurationUnit] = useState<"seconds" | "minutes">("minutes");
  const [endSeconds, setEndSeconds] = useState(60);
  const [audio, setAudio] = useState(true);

  // App State
  const [submitting, setSubmitting] = useState(false);
  const [downloadingId, setDownloadingId] = useState<number | null>(null);
  const [resumingJobId, setResumingJobId] = useState<number | null>(null);
  const [expandedJobId, setExpandedJobId] = useState<number | null>(null);
  const [scenesByJobId, setScenesByJobId] = useState<Record<number, VideoScene[]>>({});
  const [error, setError] = useState<string | null>(null);
  const [jobs, setJobs] = useState<VideoGenerationJob[]>([]);
  const [savedVideos, setSavedVideos] = useState<SavedVideo[]>([]);
  const [credits, setCredits] = useState<number>(400);

  const isMultiClipQuick = endSeconds > 10;
  const effectiveModel = model;
  const effectiveAudio = audio && !isWan2Model(effectiveModel);
  const effectiveDirectorAudio = audio && !isWan2Model(directorModel);
  const hasActiveRenderJob = jobs.some((j) =>
    ["QUEUED", "RENDERING", "PROCESSING"].includes(j.status.toUpperCase())
  );
  const estimatedCost = calculateVideoCredits(endSeconds, resolution, effectiveAudio, effectiveModel);
  const totalSegments = isMultiClipQuick ? Math.ceil(endSeconds / 5) : 1;

  const fetchScenesForJob = useCallback(async (jobId: number) => {
    try {
      const scenes = await api.getJobScenes(jobId);
      setScenesByJobId((prev) => ({ ...prev, [jobId]: scenes }));
    } catch (err) {
      console.error(`Failed to load scenes for job ${jobId}`, err);
    }
  }, []);

  const refreshData = useCallback(async () => {
    try {
      const [bal, myJobs, mySaved] = await Promise.all([
        api.getBalance(),
        api.getMyJobs(),
        api.getSavedVideos(),
      ]);
      const reversedJobs = [...myJobs].reverse();
      setCredits(bal.remainingCredits);
      setJobs(reversedJobs);
      setSavedVideos([...mySaved].reverse());
      window.dispatchEvent(new Event("credits-updated"));

      // Refresh scene breakdown for currently expanded or active multi-scene job
      const targetJobIds = new Set<number>();
      if (expandedJobId) targetJobIds.add(expandedJobId);
      reversedJobs.forEach((j) => {
        if (
          ["QUEUED", "RENDERING"].includes(j.status.toUpperCase()) &&
          (j.totalSegments ?? 1) > 1
        ) {
          targetJobIds.add(j.id);
        }
      });
      await Promise.all(Array.from(targetJobIds).map((id) => fetchScenesForJob(id)));
    } catch (err) {
      console.error("Failed to fetch studio state", err);
    }
  }, [expandedJobId, fetchScenesForJob]);

  useEffect(() => {
    if (!getToken()) {
      router.push("/login");
      return;
    }
    refreshData();
  }, [router, refreshData]);

  // Auto-poll every 6 seconds if any job is QUEUED or RENDERING
  useEffect(() => {
    const hasActiveJob = jobs.some((j) =>
      ["QUEUED", "RENDERING"].includes(j.status.toUpperCase())
    );
    if (!hasActiveJob) return;

    const timer = setInterval(() => {
      refreshData();
    }, 6000);

    return () => clearInterval(timer);
  }, [jobs, refreshData]);

  const handleGenerate = async (e: React.FormEvent) => {
    e.preventDefault();
    if (submitting || hasActiveRenderJob) return;
    setError(null);
    setSubmitting(true);

    try {
      const created = await api.generateVideo({
        name,
        prompt,
        targetDurationSeconds: endSeconds,
        endSeconds,
        durationMinutes: durationUnit === "minutes" ? Math.round(endSeconds / 60) : undefined,
        aspectRatio,
        resolution,
        model: effectiveModel,
        audio: effectiveAudio,
      });
      if ((created.totalSegments ?? 1) > 1) {
        setExpandedJobId(created.id);
      }
      await refreshData();
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : "Failed to start video generation");
    } finally {
      setSubmitting(false);
    }
  };

  // AI Director Mode -> Existing VideoGenerationService
    const handleDirectorGenerate = async (
      scenes: ScenePlan[],
      title: string,
      targetDurationSeconds: number,
      startImage?: string
    ) => {
      if (submitting || hasActiveRenderJob || scenes.length === 0) return;
      setError(null);
      setSubmitting(true);

      try {
        const combinedPrompt = scenes
          .map((s) => `Scene ${s.sceneNumber}: ${s.magicHourPrompt}`)
          .join("\n\n");

        const scenesTotalSeconds = scenes.reduce((sum, s) => sum + (s.durationSeconds || 5), 0);
        const totalSeconds = Math.max(5, scenesTotalSeconds || targetDurationSeconds);
        const directorAudio = audio && !isWan2Model(directorModel);

        const created = await api.generateVideo({
          name: title || "AI Directed Video",
          prompt: combinedPrompt,
          targetDurationSeconds: totalSeconds,
          endSeconds: totalSeconds,
          durationMinutes:
            totalSeconds >= 60 && totalSeconds % 60 === 0 ? totalSeconds / 60 : undefined,
          aspectRatio,
          resolution,
          model: directorModel,
          audio: directorAudio,
          startImage: startImage || undefined,
          scenes: scenes.map((s) => ({
            sceneNumber: s.sceneNumber,
            durationSeconds: s.durationSeconds || 5,
            actionSummary: s.actionSummary,
            magicHourPrompt: s.magicHourPrompt,
            freshAnchor: s.freshAnchor,
          })),
        });

        setExpandedJobId(created.id);
        await refreshData();
      } catch (err: unknown) {
        setError(err instanceof Error ? err.message : "Failed to start director video generation");
      } finally {
        setSubmitting(false);
      }
    };

  const handleToggleJobScenes = async (jobId: number) => {
    if (expandedJobId === jobId) {
      setExpandedJobId(null);
      return;
    }
    setExpandedJobId(jobId);
    await fetchScenesForJob(jobId);
  };

  const handleResumeJob = async (jobId: number) => {
    if (resumingJobId || hasActiveRenderJob) return;
    setError(null);
    setResumingJobId(jobId);
    try {
      await api.resumeVideoJob(jobId);
      setExpandedJobId(jobId);
      await refreshData();
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : "Failed to resume job");
    } finally {
      setResumingJobId(null);
    }
  };

  const estimateDirectorCost = (durationSeconds: number, _sceneCount: number) => {
    const directorAudio = audio && !isWan2Model(directorModel);
    return calculateVideoCredits(durationSeconds, resolution, directorAudio, directorModel);
  };

  const handleDownload = async (video: SavedVideo) => {
    setDownloadingId(video.id);
    try {
      await api.downloadSavedVideo(video.id, `${video.title || "magic-video"}_${video.id}.mp4`);
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : "Download failed");
    } finally {
      setDownloadingId(null);
    }
  };

  const formatDurationLabel = (secs: number) => {
    if (secs >= 60) {
      const mins = Math.floor(secs / 60);
      const rem = secs % 60;
      return rem > 0 ? `${mins}m ${rem}s` : `${mins} min${mins > 1 ? "s" : ""}`;
    }
    return `${secs}s`;
  };

  return (
    <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 pt-6">
      {/* Top Studio Header */}
      <motion.div
        initial={{ opacity: 0, y: 16 }}
        animate={{ opacity: 1, y: 0 }}
        className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 mb-8"
      >
        <div>
          <h1 className="text-2xl sm:text-3xl font-extrabold text-white flex items-center gap-2.5">
            <Sparkles className="w-7 h-7 text-violet-400" />
            <span>AI Video Generation Studio</span>
          </h1>
          <p className="text-sm text-slate-400 mt-1">
            Generate short clips or multi-minute AI videos with live credit calculation.
          </p>
        </div>

        <div className="flex items-center gap-3">
          <div className="px-4 py-2 rounded-2xl bg-surface border border-cyan-500/30 flex items-center gap-2">
            <Coins className="w-4 h-4 text-amber-400" />
            <span className="text-sm font-bold text-cyan-300">{credits} Credits Available</span>
          </div>
          <button
            onClick={refreshData}
            className="p-2.5 rounded-2xl bg-surface border border-white/10 text-slate-300 hover:text-white hover:border-white/25 transition-all"
            title="Refresh Jobs & Library"
          >
            <RefreshCw className="w-4 h-4" />
          </button>
        </div>
      </motion.div>

      <div className="grid grid-cols-1 lg:grid-cols-12 gap-8">
        {/* LEFT COLUMN: Mode Switcher + Composer / Director Panel */}
        <motion.div
          initial={{ opacity: 0, x: -20 }}
          animate={{ opacity: 1, x: 0 }}
          transition={{ duration: 0.45 }}
          className="lg:col-span-5 space-y-4"
        >
          {/* Mode Toggle Tabs */}
          <div className="grid grid-cols-2 p-1 rounded-2xl bg-surface/90 border border-white/10">
            <button
              type="button"
              onClick={() => setStudioMode("quick")}
              className={`py-2.5 rounded-xl text-xs font-bold flex items-center justify-center gap-2 transition-all ${
                studioMode === "quick"
                  ? "bg-violet-600 text-white shadow-lg shadow-violet-600/25"
                  : "text-slate-400 hover:text-white"
              }`}
            >
              <Wand2 className="w-4 h-4" />
              <span>Quick Create</span>
            </button>
            <button
              type="button"
              onClick={() => setStudioMode("director")}
              className={`py-2.5 rounded-xl text-xs font-bold flex items-center justify-center gap-2 transition-all ${
                studioMode === "director"
                  ? "bg-gradient-to-r from-violet-600 to-cyan-500 text-white shadow-lg shadow-cyan-500/25"
                  : "text-slate-400 hover:text-white"
              }`}
            >
              <Clapperboard className="w-4 h-4" />
              <span>AI Director Mode</span>
            </button>
          </div>

          {studioMode === "director" ? (
            <div className="space-y-4">
              {error && (
                <div className="p-3.5 rounded-xl bg-rose-500/15 border border-rose-500/40 text-rose-300 text-xs flex items-start gap-2">
                  <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
                  <span>{error}</span>
                </div>
              )}

              {/* Compact Output Settings for Director Mode */}
              <div className="p-4 rounded-2xl bg-surface/90 border border-white/10 space-y-3">
                <div>
                  <label className="block text-[10px] font-semibold uppercase tracking-wider text-slate-400 mb-1">
                    Video Model
                  </label>
                  <select
                    value={directorModel}
                    onChange={(e) => {
                      const next = e.target.value;
                      setDirectorModel(next);
                      if (isWan2Model(next)) setAudio(false);
                    }}
                    className="w-full px-2.5 py-2 rounded-lg bg-card border border-white/10 text-xs text-white focus:outline-none focus:border-cyan-400"
                  >
                    {VIDEO_MODELS.map((m) => (
                      <option key={m.id} value={m.id}>
                        {m.label} ({m.tag})
                      </option>
                    ))}
                  </select>
                </div>

                <div className="grid grid-cols-3 gap-3">
                  <div>
                    <label className="block text-[10px] font-semibold uppercase tracking-wider text-slate-400 mb-1">
                      Ratio
                    </label>
                    <select
                      value={aspectRatio}
                      onChange={(e) => setAspectRatio(e.target.value)}
                      className="w-full px-2.5 py-1.5 rounded-lg bg-card border border-white/10 text-xs text-white focus:outline-none focus:border-cyan-400"
                    >
                      <option value="16:9">16:9</option>
                      <option value="9:16">9:16</option>
                      <option value="1:1">1:1</option>
                    </select>
                  </div>
                  <div>
                    <label className="block text-[10px] font-semibold uppercase tracking-wider text-slate-400 mb-1">
                      Resolution
                    </label>
                    <select
                      value={resolution}
                      onChange={(e) => setResolution(e.target.value)}
                      className="w-full px-2.5 py-1.5 rounded-lg bg-card border border-white/10 text-xs text-white focus:outline-none focus:border-cyan-400"
                    >
                      <option value="480p">480p</option>
                      <option value="720p">720p</option>
                      <option value="1080p">1080p</option>
                    </select>
                  </div>
                  <div>
                    <label className="block text-[10px] font-semibold uppercase tracking-wider text-slate-400 mb-1">
                      AI Audio
                    </label>
                    <button
                      type="button"
                      disabled={isWan2Model(directorModel)}
                      onClick={() => setAudio(!audio)}
                      className={`w-full py-1.5 px-2.5 rounded-lg border text-xs font-semibold flex items-center justify-center gap-1.5 transition-all disabled:opacity-40 ${
                        effectiveDirectorAudio
                          ? "bg-cyan-500/20 border-cyan-400 text-cyan-200"
                          : "bg-card border-white/10 text-slate-400"
                      }`}
                    >
                      {effectiveDirectorAudio ? (
                        <Volume2 className="w-3.5 h-3.5" />
                      ) : (
                        <VolumeX className="w-3.5 h-3.5" />
                      )}
                      <span>{effectiveDirectorAudio ? "On" : "Off"}</span>
                    </button>
                  </div>
                </div>
              </div>

              <DirectorModePanel
                isGeneratingVideo={submitting || hasActiveRenderJob}
                onGenerateFullVideo={handleDirectorGenerate}
                estimateCost={estimateDirectorCost}
                availableCredits={credits}
              />
            </div>
          ) : (
            <form
              onSubmit={handleGenerate}
              className="p-6 sm:p-7 rounded-3xl bg-surface/90 border border-white/10 backdrop-blur-xl shadow-2xl space-y-5"
            >
              <div className="flex items-center justify-between">
                <h2 className="text-lg font-bold text-white flex items-center gap-2">
                  <Wand2 className="w-5 h-5 text-cyan-400" />
                  <span>Create New Video</span>
                </h2>
                <span className="text-xs px-2.5 py-1 rounded-full bg-violet-500/15 text-violet-300 border border-violet-500/30 font-medium">
                  {isMultiClipQuick ? `Multi-Clip (${totalSegments}×5s)` : resolution}
                </span>
              </div>

              {error && (
                <div className="p-3.5 rounded-xl bg-rose-500/15 border border-rose-500/40 text-rose-300 text-xs flex items-start gap-2">
                  <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
                  <span>{error}</span>
                </div>
              )}

              <div>
                <label className="block text-xs font-semibold uppercase tracking-wider text-slate-400 mb-2">
                  Clip Title
                </label>
                <input
                  type="text"
                  required
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  className="w-full px-4 py-2.5 rounded-xl bg-card border border-white/10 text-sm text-white focus:outline-none focus:border-violet-500"
                />
              </div>

              <div>
                <div className="flex items-center justify-between mb-2">
                  <label className="text-xs font-semibold uppercase tracking-wider text-slate-400">
                    Visual Prompt
                  </label>
                  <button
                    type="button"
                    onClick={() =>
                      setPrompt(
                        SAMPLE_PROMPTS[(SAMPLE_PROMPTS.indexOf(prompt) + 1) % SAMPLE_PROMPTS.length]
                      )
                    }
                    className="text-xs text-cyan-400 hover:underline"
                  >
                    Inspire me
                  </button>
                </div>
                <textarea
                  rows={4}
                  required
                  value={prompt}
                  onChange={(e) => setPrompt(e.target.value)}
                  placeholder="Describe camera motion, lighting, subject, and atmosphere..."
                  className="w-full p-3.5 rounded-xl bg-card border border-white/10 text-sm text-white placeholder-slate-500 focus:outline-none focus:border-violet-500 resize-none leading-relaxed"
                />
              </div>

              {/* Duration Selector (Minutes or Seconds) */}
              <div>
                <div className="flex items-center justify-between mb-2">
                  <label className="text-xs font-semibold uppercase tracking-wider text-slate-400">
                    Duration ({formatDurationLabel(endSeconds)})
                  </label>
                  <div className="flex rounded-lg bg-card p-0.5 border border-white/10 text-[11px]">
                    <button
                      type="button"
                      onClick={() => {
                        setDurationUnit("minutes");
                        setEndSeconds(60);
                      }}
                      className={`px-2.5 py-1 rounded-md font-semibold transition-all ${
                        durationUnit === "minutes"
                          ? "bg-violet-600 text-white"
                          : "text-slate-400 hover:text-white"
                      }`}
                    >
                      Minutes (1–5m)
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        setDurationUnit("seconds");
                        setEndSeconds(8);
                      }}
                      className={`px-2.5 py-1 rounded-md font-semibold transition-all ${
                        durationUnit === "seconds"
                          ? "bg-violet-600 text-white"
                          : "text-slate-400 hover:text-white"
                      }`}
                    >
                      Seconds
                    </button>
                  </div>
                </div>

                {durationUnit === "minutes" ? (
                  <div className="grid grid-cols-5 gap-1.5">
                    {[1, 2, 3, 4, 5].map((min) => {
                      const secs = min * 60;
                      return (
                        <button
                          key={min}
                          type="button"
                          onClick={() => setEndSeconds(secs)}
                          className={`py-2 rounded-xl border text-xs font-semibold transition-all ${
                            endSeconds === secs
                              ? "bg-cyan-500/20 border-cyan-400 text-cyan-200"
                              : "bg-card border-white/10 text-slate-400 hover:text-white"
                          }`}
                        >
                          {min}m
                        </button>
                      );
                    })}
                  </div>
                ) : (
                  <div className="grid grid-cols-4 gap-1.5">
                    {[5, 8, 15, 30].map((sec) => (
                      <button
                        key={sec}
                        type="button"
                        onClick={() => setEndSeconds(sec)}
                        className={`py-2 rounded-xl border text-xs font-semibold transition-all ${
                          endSeconds === sec
                            ? "bg-cyan-500/20 border-cyan-400 text-cyan-200"
                            : "bg-card border-white/10 text-slate-400 hover:text-white"
                        }`}
                      >
                        {sec}s
                      </button>
                    ))}
                  </div>
                )}
              </div>

              {/* Model Selection */}
              <div>
                <label className="block text-xs font-semibold uppercase tracking-wider text-slate-400 mb-2">
                  AI Model
                </label>
                <div className="grid grid-cols-2 sm:grid-cols-3 gap-2">
                  {VIDEO_MODELS.map((m) => (
                    <button
                      key={m.id}
                      type="button"
                      onClick={() => {
                        setModel(m.id);
                        if (isWan2Model(m.id)) setAudio(false);
                      }}
                      className={`p-2.5 rounded-xl border text-left transition-all ${
                        effectiveModel === m.id
                          ? "bg-violet-600/20 border-violet-500 text-white"
                          : "bg-card border-white/10 text-slate-400 hover:text-white"
                      }`}
                    >
                      <div className="text-xs font-bold">{m.label}</div>
                      <div className="text-[10px] text-slate-400 mt-0.5">{m.tag}</div>
                    </button>
                  ))}
                </div>
              </div>

              {/* Aspect Ratio & Resolution */}
              <div className="grid grid-cols-2 gap-4">
                <div>
                  <label className="block text-xs font-semibold uppercase tracking-wider text-slate-400 mb-2">
                    Aspect Ratio
                  </label>
                  <div className="grid grid-cols-3 gap-1.5">
                    {["16:9", "9:16", "1:1"].map((ratio) => (
                      <button
                        key={ratio}
                        type="button"
                        onClick={() => setAspectRatio(ratio)}
                        className={`py-2 rounded-xl border text-xs font-semibold transition-all ${
                          aspectRatio === ratio
                            ? "bg-cyan-500/20 border-cyan-400 text-cyan-200"
                            : "bg-card border-white/10 text-slate-400 hover:text-white"
                        }`}
                      >
                        {ratio}
                      </button>
                    ))}
                  </div>
                </div>

                <div>
                  <label className="block text-xs font-semibold uppercase tracking-wider text-slate-400 mb-2">
                    Resolution
                  </label>
                  <div className="grid grid-cols-3 gap-1.5">
                    {[
                      { id: "480p", label: "480p" },
                      { id: "720p", label: "720p" },
                      { id: "1080p", label: "1080p" },
                    ].map((res) => (
                      <button
                        key={res.id}
                        type="button"
                        onClick={() => setResolution(res.id)}
                        className={`py-2 rounded-xl border text-xs font-semibold transition-all ${
                          resolution === res.id
                            ? "bg-cyan-500/20 border-cyan-400 text-cyan-200"
                            : "bg-card border-white/10 text-slate-400 hover:text-white"
                        }`}
                      >
                        {res.label}
                      </button>
                    ))}
                  </div>
                </div>
              </div>

              {/* Audio Toggle */}
              <div className="flex items-center justify-between p-3 rounded-xl bg-card border border-white/10">
                <div className="flex items-center gap-2.5">
                  {effectiveAudio ? (
                    <Volume2 className="w-4 h-4 text-cyan-400" />
                  ) : (
                    <VolumeX className="w-4 h-4 text-slate-500" />
                  )}
                  <div>
                    <div className="text-xs font-semibold text-white">Synchronized AI Audio</div>
                    <div className="text-[11px] text-slate-400">
                      {isWan2Model(effectiveModel)
                        ? "Not supported on Wan 2.2"
                        : effectiveModel.includes("minimax")
                        ? "+6 credits/sec"
                        : effectiveModel.includes("seedance") || effectiveModel.includes("wan-3")
                        ? "Native audio included"
                        : "+4 credits/sec"}
                    </div>
                  </div>
                </div>
                <button
                  type="button"
                  disabled={isWan2Model(effectiveModel)}
                  onClick={() => setAudio(!audio)}
                  className={`w-11 h-6 rounded-full transition-colors p-0.5 ${
                    effectiveAudio ? "bg-cyan-500" : "bg-slate-700"
                  }`}
                >
                  <div
                    className={`w-5 h-5 rounded-full bg-white transition-transform ${
                      effectiveAudio ? "translate-x-5" : "translate-x-0"
                    }`}
                  />
                </button>
              </div>

              {/* Live Credit Breakdown Box */}
              <div className="p-3.5 rounded-2xl bg-card/90 border border-white/10 flex items-center justify-between text-xs">
                <div>
                  <div className="text-slate-400">
                    Cost ({formatDurationLabel(endSeconds)} • {effectiveModel} • {resolution}
                    {effectiveAudio ? " + Audio" : ""})
                  </div>
                  <div className="text-base font-extrabold text-white mt-0.5">
                    {estimatedCost} Credits
                  </div>
                </div>
                <div className="text-right">
                  <div className="text-slate-400">Remaining After</div>
                  <div
                    className={`text-sm font-bold mt-0.5 ${
                      credits >= estimatedCost ? "text-emerald-400" : "text-rose-400"
                    }`}
                  >
                    {credits - estimatedCost} Credits
                  </div>
                </div>
              </div>

              {credits < estimatedCost && (
                <p className="text-xs text-rose-400">
                  You need {estimatedCost - credits} more credits for a {formatDurationLabel(endSeconds)} video.
                </p>
              )}

              {/* Submit Button */}
              <motion.button
                whileHover={{ scale: submitting || hasActiveRenderJob ? 1 : 1.01 }}
                whileTap={{ scale: submitting || hasActiveRenderJob ? 1 : 0.99 }}
                disabled={submitting || hasActiveRenderJob || credits < estimatedCost}
                type="submit"
                className="w-full py-4 rounded-2xl font-bold text-white bg-gradient-to-r from-violet-600 via-fuchsia-600 to-cyan-500 shadow-xl shadow-violet-600/25 hover:opacity-95 disabled:opacity-40 disabled:cursor-not-allowed transition-all flex items-center justify-center gap-2"
              >
                <Sparkles className="w-5 h-5" />
                <span>
                  {submitting
                    ? "Submitting to Magic Hour..."
                    : hasActiveRenderJob
                    ? "Rendering in Progress — Please Wait..."
                    : `Generate ${formatDurationLabel(endSeconds)} Video (${estimatedCost} Credits)`}
                </span>
              </motion.button>
            </form>
          )}
        </motion.div>

        {/* RIGHT COLUMN: Live Render Queue + Saved Videos with Download Links */}
        <motion.div
          initial={{ opacity: 0, x: 20 }}
          animate={{ opacity: 1, x: 0 }}
          transition={{ duration: 0.45 }}
          className="lg:col-span-7 space-y-8"
        >
          {/* SAVED VIDEOS & DOWNLOAD LINKS */}
          <div className="p-6 sm:p-7 rounded-3xl bg-surface/90 border border-white/10 backdrop-blur-xl shadow-2xl">
            <div className="flex items-center justify-between mb-5">
              <h2 className="text-lg font-bold text-white flex items-center gap-2">
                <Film className="w-5 h-5 text-emerald-400" />
                <span>Saved Videos &amp; Downloads ({savedVideos.length})</span>
              </h2>
              <span className="text-xs text-slate-400">Ready to download as .MP4</span>
            </div>

            {savedVideos.length === 0 ? (
              <div className="text-center py-12 px-4 rounded-2xl bg-card/50 border border-dashed border-white/10">
                <Film className="w-10 h-10 text-slate-600 mx-auto mb-3" />
                <p className="text-sm font-medium text-slate-300">No saved videos yet</p>
                <p className="text-xs text-slate-500 mt-1">
                  Submit a prompt on the left. Once rendering completes, your download link will appear here automatically.
                </p>
              </div>
            ) : (
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                <AnimatePresence>
                  {savedVideos.map((video) => {
                    const matchingJob = jobs.find((j) => j.id === video.generationJobId);
                    return (
                      <motion.div
                        key={video.id}
                        initial={{ opacity: 0, scale: 0.95 }}
                        animate={{ opacity: 1, scale: 1 }}
                        exit={{ opacity: 0 }}
                        className="p-4 rounded-2xl bg-card border border-white/10 hover:border-cyan-500/40 transition-all flex flex-col justify-between group"
                      >
                        <div>
                          <div className="relative aspect-video rounded-xl bg-obsidian overflow-hidden mb-3 border border-white/5 flex items-center justify-center">
                            {matchingJob?.downloadUrl ? (
                              <video
                                src={matchingJob.downloadUrl}
                                controls
                                className="w-full h-full object-cover"
                              />
                            ) : (
                              <div className="text-center p-4">
                                <CheckCircle2 className="w-8 h-8 text-emerald-400 mx-auto mb-1" />
                                <span className="text-xs text-slate-400">Archived on Server</span>
                              </div>
                            )}
                          </div>

                          <div className="flex items-start justify-between gap-2">
                            <h3 className="font-bold text-sm text-white line-clamp-1">
                              {video.title}
                            </h3>
                            <span className="text-[11px] px-2 py-0.5 rounded-md bg-emerald-500/15 text-emerald-300 font-semibold shrink-0">
                              {formatDurationLabel(video.durationSeconds)} MP4
                            </span>
                          </div>

                          <p className="text-xs text-slate-400 line-clamp-2 mt-1.5">
                            {video.prompt}
                          </p>
                        </div>

                        <div className="mt-4 pt-3 border-t border-white/10 flex items-center justify-between gap-2">
                          <span className="text-[11px] text-slate-500">
                            {(video.fileSizeBytes / (1024 * 1024)).toFixed(2)} MB
                          </span>

                          <div className="flex items-center gap-2">
                            {matchingJob?.downloadUrl && (
                              <a
                                href={matchingJob.downloadUrl}
                                target="_blank"
                                rel="noreferrer"
                                className="p-2 rounded-xl bg-white/5 hover:bg-white/10 text-slate-300 transition-colors"
                                title="Open Direct CDN Link"
                              >
                                <ExternalLink className="w-3.5 h-3.5" />
                              </a>
                            )}

                            <button
                              onClick={() => handleDownload(video)}
                              disabled={downloadingId === video.id}
                              className="px-3.5 py-2 rounded-xl text-xs font-bold bg-gradient-to-r from-emerald-500 to-cyan-500 text-slate-950 hover:opacity-95 transition-all flex items-center gap-1.5 shadow-lg shadow-emerald-500/20"
                            >
                              <Download className="w-3.5 h-3.5" />
                              <span>
                                {downloadingId === video.id ? "Downloading..." : "Download MP4"}
                              </span>
                            </button>
                          </div>
                        </div>
                      </motion.div>
                    );
                  })}
                </AnimatePresence>
              </div>
            )}
          </div>

          {/* ACTIVE & RECENT GENERATION JOBS */}
          <div className="p-6 sm:p-7 rounded-3xl bg-surface/90 border border-white/10 backdrop-blur-xl shadow-2xl">
            <h2 className="text-lg font-bold text-white flex items-center gap-2 mb-4">
              <Clock className="w-5 h-5 text-violet-400" />
              <span>Generation Queue &amp; History</span>
            </h2>

            {jobs.length === 0 ? (
              <p className="text-xs text-slate-500">No generation jobs submitted yet.</p>
            ) : (
              <div className="space-y-3">
                {jobs.map((job) => {
                  const status = job.status.toUpperCase();
                  const isActive = status === "QUEUED" || status === "RENDERING";
                  const isComplete = status === "COMPLETE";
                  const isFailed = status === "FAILED";
                  const totalSegs = job.totalSegments ?? 1;
                  const completedSegs = job.completedSegments ?? 0;
                  const isMulti = totalSegs > 1;
                  const segProgress = isMulti
                    ? ` • Scene ${Math.min(completedSegs + (isComplete ? 0 : 1), totalSegs)}/${totalSegs}`
                    : "";
                  const progressPct = isMulti
                    ? Math.min(100, Math.round((completedSegs / totalSegs) * 100))
                    : isComplete
                    ? 100
                    : 0;
                  const isExpanded = expandedJobId === job.id;
                  const jobScenes = scenesByJobId[job.id] ?? [];

                  return (
                    <motion.div
                      key={job.id}
                      layout
                      className="p-4 rounded-2xl bg-card/80 border border-white/10 space-y-3"
                    >
                      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                        <div className="space-y-1 min-w-0">
                          <div className="flex flex-wrap items-center gap-2">
                            <span className="font-semibold text-sm text-white">{job.name}</span>
                            <span className="text-[11px] px-2 py-0.5 rounded bg-white/5 text-slate-400">
                              {job.model} • {job.aspectRatio} • {formatDurationLabel(job.durationSeconds)}
                              {segProgress}
                            </span>
                          </div>
                          <p className="text-xs text-slate-400 line-clamp-1">
                            {job.currentSceneSummary || job.prompt}
                          </p>
                        </div>

                        <div className="flex items-center gap-2 shrink-0">
                          {isMulti && (
                            <button
                              type="button"
                              onClick={() => handleToggleJobScenes(job.id)}
                              className="px-2.5 py-1 rounded-full text-[11px] font-semibold bg-white/5 hover:bg-white/10 text-slate-300 border border-white/10 flex items-center gap-1"
                            >
                              <span>
                                Scenes ({completedSegs}/{totalSegs})
                              </span>
                              {isExpanded ? (
                                <ChevronUp className="w-3 h-3" />
                              ) : (
                                <ChevronDown className="w-3 h-3" />
                              )}
                            </button>
                          )}

                          {isFailed && isMulti && (
                            <button
                              type="button"
                              disabled={resumingJobId === job.id || hasActiveRenderJob}
                              onClick={() => handleResumeJob(job.id)}
                              className="px-2.5 py-1 rounded-full text-[11px] font-bold bg-cyan-500/20 hover:bg-cyan-500/30 text-cyan-200 border border-cyan-500/40 disabled:opacity-40 flex items-center gap-1"
                              title="Resume from the first failed/pending scene without regenerating finished clips"
                            >
                              <RotateCcw className="w-3 h-3" />
                              <span>{resumingJobId === job.id ? "Resuming..." : "Resume"}</span>
                            </button>
                          )}

                          <span
                            className={`px-3 py-1 rounded-full text-xs font-bold flex items-center gap-1.5 ${
                              isComplete
                                ? "bg-emerald-500/15 text-emerald-300 border border-emerald-500/30"
                                : isActive
                                ? "bg-amber-500/15 text-amber-300 border border-amber-500/30 animate-pulse"
                                : "bg-rose-500/15 text-rose-300 border border-rose-500/30"
                            }`}
                          >
                            {isActive && <RefreshCw className="w-3 h-3 animate-spin" />}
                            {isComplete && <CheckCircle2 className="w-3 h-3" />}
                            <span>{status}</span>
                          </span>
                        </div>
                      </div>

                      {isMulti && (
                        <div className="w-full h-1.5 rounded-full bg-slate-800 overflow-hidden">
                          <div
                            className={`h-full transition-all duration-500 ${
                              isFailed
                                ? "bg-rose-500"
                                : isComplete
                                ? "bg-emerald-400"
                                : "bg-gradient-to-r from-violet-500 to-cyan-400"
                            }`}
                            style={{ width: `${Math.max(progressPct, isActive ? 6 : 0)}%` }}
                          />
                        </div>
                      )}

                      {isExpanded && isMulti && (
                        <div className="pt-2 border-t border-white/10 space-y-1.5 max-h-60 overflow-y-auto pr-1">
                          {jobScenes.length === 0 ? (
                            <p className="text-[11px] text-slate-500">
                              No per-scene breakdown stored for this job.
                            </p>
                          ) : (
                            jobScenes.map((scene) => {
                              const scStatus = (scene.status || "PENDING").toUpperCase();
                              const scActive = scStatus === "QUEUED" || scStatus === "RENDERING";
                              const scDone = scStatus === "COMPLETE";
                              const scFail = scStatus === "FAILED";
                              return (
                                <div
                                  key={scene.id}
                                  className="px-3 py-2 rounded-xl bg-slate-950/60 border border-white/5 flex items-center justify-between gap-2 text-[11px]"
                                >
                                  <div className="min-w-0">
                                    <div className="flex items-center gap-1.5">
                                      <span className="font-bold text-slate-200">
                                        Scene {scene.sceneNumber} ({scene.durationSeconds}s)
                                      </span>
                                      <span className="text-[10px] px-1.5 py-0.5 rounded bg-white/5 text-slate-400">
                                        {scene.sceneIndex === 0 || scene.freshAnchor ? "T2V" : "I2V"}
                                      </span>
                                    </div>
                                    <p className="text-slate-400 truncate">
                                      {scene.actionSummary || scene.prompt}
                                    </p>
                                    {scene.errorMessage && (
                                      <p className="text-rose-400 truncate mt-0.5">
                                        {scene.errorMessage}
                                      </p>
                                    )}
                                  </div>
                                  <span
                                    className={`px-2 py-0.5 rounded-full font-semibold shrink-0 ${
                                      scDone
                                        ? "bg-emerald-500/15 text-emerald-300"
                                        : scActive
                                        ? "bg-amber-500/15 text-amber-300"
                                        : scFail
                                        ? "bg-rose-500/15 text-rose-300"
                                        : "bg-slate-800 text-slate-400"
                                    }`}
                                  >
                                    {scStatus}
                                  </span>
                                </div>
                              );
                            })
                          )}
                        </div>
                      )}
                    </motion.div>
                  );
                })}
              </div>
            )}
          </div>
        </motion.div>
      </div>
    </div>
  );
}