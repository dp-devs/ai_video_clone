import { encryptPassword } from "./crypto";

// Uses Next.js rewrite proxy (/api -> http://api-gateway:8080/api) to avoid CORS issues
const API_BASE = "";

export interface UserBalance {
  userId: number;
  email: string;
  remainingCredits: number;
  totalCreditsUsed: number;
}

export interface VideoGenerationJob {
  id: number;
  userId: number;
  externalProjectId: string;
  name: string;
  prompt: string;
  model: string;
  resolution: string;
  aspectRatio: string;
  durationSeconds: number;
  totalSegments?: number;
  completedSegments?: number;
  consecutiveI2vCount?: number;
  currentSceneSummary?: string;
  creditsCharged: number;
  status: string; // QUEUED, RENDERING, COMPLETE, FAILED
  downloadUrl?: string;
  createdAt: string;
}

export interface VideoScene {
  id: number;
  jobId: number;
  sceneIndex: number;
  sceneNumber: number;
  durationSeconds: number;
  prompt: string;
  actionSummary?: string;
  freshAnchor?: boolean;
  externalProjectId?: string;
  status: string; // PENDING, QUEUED, RENDERING, COMPLETE, FAILED
  clipPath?: string;
  downloadUrl?: string;
  retryCount?: number;
  errorMessage?: string;
  createdAt?: string;
  updatedAt?: string;
}

export interface SavedVideo {
  id: number;
  userId: number;
  generationJobId: number;
  externalProjectId: string;
  title: string;
  prompt: string;
  durationSeconds: number;
  storagePath: string;
  fileSizeBytes: number;
  savedAt: string;
}

export interface AdminUserSummary {
  id: number;
  email: string;
  role: string;
  remainingCredits: number;
  totalCreditsUsed: number;
}

export interface ServerMagicHourKey {
  index: number;
  key: string;
  masked: string;
}

export interface MagicHourKeyCreditsEntry {
  key: string;
  credits?: number;
  error?: string;
}

export interface MagicHourCreditsSummary {
  totalCombinedCredits: number;
  activeKeyCount: number;
  keys: MagicHourKeyCreditsEntry[];
}

export interface AdminAnalytics {
  totalJobs: number;
  completedJobs: number;
  activeJobs: number;
  failedJobs: number;
  successRate: number;
  totalDurationSeconds: number;
  totalCreditsCharged: number;
  byModel: Record<string, number>;
  byResolution: Record<string, number>;
  recentJobs: {
    id: number;
    userId: number;
    name: string;
    model: string;
    resolution: string;
    durationSeconds: number;
    creditsCharged: number;
    status: string;
    createdAt: string | null;
  }[];
}

export interface ServiceHealthItem {
  name: string;
  category: "core" | "logging";
  status: "UP" | "DOWN";
  responseTimeMs: number;
  detail?: string;
}

export interface SystemHealthResponse {
  overallStatus: "ALL_UP" | "CORE_UP" | "DEGRADED";
  checkedAt: string;
  services: ServiceHealthItem[];
}

export interface CharacterInput {
  name: string;
  description: string;
  referenceImage?: string; // Optional base64 data URL
}
export interface ScenePlan {
  sceneNumber: number;
  durationSeconds: number;
  actionSummary: string;
  magicHourPrompt: string;
  cameraMovement: string;
  freshAnchor?: boolean;
}

export interface SceneInputPayload {
  sceneNumber: number;
  durationSeconds: number;
  actionSummary?: string;
  magicHourPrompt: string;
  freshAnchor?: boolean;
}

export interface StoryboardResponse {
  title: string;
  characterBible: string;
  visualStyle: string;
  scenes: ScenePlan[];
}

/**
- Matches backend VideoGenerationService.calculateCredits() exactly:
- Base: 12 credits/sec (e.g. 5s = 60, 1 min = 720)
- Resolution multiplier: 480p = 1.0x, 720p = 1.5x, 1080p = 2.0x
- Audio: +4 credits/sec if enabled
- Model-aware rates:
- - minimax-h3: 18 base/sec + 6 audio/sec
- - wan-2.2:    15 base/sec, no audio
- - wan-3.0:    18 base/sec, native audio included
- - seedance:   16 base/sec, native audio included
- - ltx-2.5:    12 base/sec + 4 audio/sec
 */
export function calculateVideoCredits(
  durationSeconds: number,
  resolution: string = "480p",
  audio: boolean = true,
  model: string = "ltx-2.5"
): number {
  const normalizedRes = (resolution || "480p").toLowerCase();
  const resMultiplier =
    normalizedRes === "1080p" ? 2.0 : normalizedRes === "720p" ? 1.5 : 1.0;
  const normalizedModel = (model || "ltx-2.5").toLowerCase();

  let baseRatePerSec = 12;
  let audioRatePerSec = 4;

  if (normalizedModel.includes("minimax")) {
    baseRatePerSec = 18;
    audioRatePerSec = 6;
  } else if (normalizedModel.includes("wan-2")) {
    baseRatePerSec = 15;
    audioRatePerSec = 0;
  } else if (normalizedModel.includes("wan-3")) {
    baseRatePerSec = 18;
    audioRatePerSec = 0;
  } else if (normalizedModel.includes("seedance")) {
    baseRatePerSec = 16;
    audioRatePerSec = 0;
  }

  const base = Math.ceil(durationSeconds * baseRatePerSec * resMultiplier);
  const audioCost = audio && audioRatePerSec > 0 ? durationSeconds * audioRatePerSec : 0;
  return base + audioCost;
}

export function getToken(): string | null {
  if (typeof window === "undefined") return null;
  return localStorage.getItem("mh_token");
}

export function getRole(): string | null {
  if (typeof window === "undefined") return null;
  return localStorage.getItem("mh_role");
}

export function saveAuth(token: string, role: string, email: string) {
  localStorage.setItem("mh_token", token);
  localStorage.setItem("mh_role", role);
  localStorage.setItem("mh_email", email);
  window.dispatchEvent(new Event("auth-changed"));
}

export function clearAuth() {
  localStorage.removeItem("mh_token");
  localStorage.removeItem("mh_role");
  localStorage.removeItem("mh_email");
  window.dispatchEvent(new Event("auth-changed"));
}

async function request<T>(path: string, options: RequestInit = {}): Promise<T> {
  const token = getToken();
  const headers: Record<string, string> = {
    "Content-Type": "application/json",
    ...(options.headers as Record<string, string>),
  };
  if (token) {
    headers["Authorization"] = `Bearer ${token}`;
  }

  const res = await fetch(`${API_BASE}${path}`, {
    ...options,
    headers,
  });

  if (!res.ok) {
    let errMsg = `Request failed (${res.status})`;
    try {
      const errData = await res.json();
      errMsg = errData.message || errData.error || errMsg;
    } catch {
      // ignore json parse error
    }
    throw new Error(errMsg);
  }

  return res.json();
}

export const api = {
  // Password is AES-256-CBC encrypted before leaving the browser; role is never accepted from client
  register: (email: string, password: string) => {
    const { encryptedPassword, iv } = encryptPassword(password);
    return request<{ userId: number; email: string; role: string; remainingCredits: number }>(
      "/api/auth/register",
      {
        method: "POST",
        body: JSON.stringify({ email, encryptedPassword, iv }),
      }
    );
  },

  // Admin-only encrypted email/password login
  login: (email: string, password: string) => {
    const { encryptedPassword, iv } = encryptPassword(password);
    return request<{ token: string; role: string; email: string }>("/api/auth/login", {
      method: "POST",
      body: JSON.stringify({ email, encryptedPassword, iv }),
    });
  },

  // Google-only login for regular users (and admins whose Google email is already ADMIN)
  googleLogin: (idToken: string) =>
    request<{ token: string; role: string; email: string }>("/api/auth/google", {
      method: "POST",
      body: JSON.stringify({ idToken }),
    }),

  getSystemHealth: () => request<SystemHealthResponse>("/api/system/health"),

  getBalance: () => request<UserBalance>("/api/credits/balance"),

  generateVideo: (payload: {
      name: string;
      prompt: string;
      targetDurationSeconds?: number;
      endSeconds?: number;
      durationMinutes?: number;
      aspectRatio: string;
      resolution: string;
      model: string;
      audio: boolean;
      scenes?: SceneInputPayload[];
      startImage?: string;
    }) =>
      request<VideoGenerationJob>("/api/videos/generate", {
        method: "POST",
        body: JSON.stringify(payload),
      }),

  planDirectorStoryboard: (payload: {
      idea: string;
      targetDurationSeconds?: number;
      sceneCount?: number;
      sceneMode?: "DYNAMIC" | "FIXED";
      style: string;
      characters: CharacterInput[];
      startImage?: string;
    }) =>
      request<StoryboardResponse>("/api/videos/director/plan", {
        method: "POST",
        body: JSON.stringify(payload),
      }),

  getMyJobs: () => request<VideoGenerationJob[]>("/api/videos/generate/my-jobs"),

  getJobScenes: (jobId: number) =>
    request<VideoScene[]>(`/api/videos/generate/jobs/${jobId}/scenes`),

  resumeVideoJob: (jobId: number) =>
    request<VideoGenerationJob>(`/api/videos/generate/jobs/${jobId}/resume`, {
      method: "POST",
    }),

  getSavedVideos: () => request<SavedVideo[]>("/api/videos/saved"),

  downloadSavedVideo: async (videoId: number, filename: string) => {
    const token = getToken();
    const res = await fetch(`${API_BASE}/api/videos/saved/${videoId}/download`, {
      headers: token ? { Authorization: `Bearer ${token}` } : {},
    });
    if (!res.ok) throw new Error("Failed to download video file");

    const blob = await res.blob();
    const url = window.URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = filename.endsWith(".mp4") ? filename : `${filename}.mp4`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    window.URL.revokeObjectURL(url);
  },

  // Admin APIs
  getAllUsersAdmin: () => request<AdminUserSummary[]>("/api/admin/users"),

  addCreditsAdmin: (userId: number, creditsToAdd: number) =>
    request<AdminUserSummary>(`/api/admin/users/${userId}/credits/add?creditsToAdd=${creditsToAdd}`, {
      method: "POST",
    }),

  updateUserAdmin: (userId: number, payload: { remainingCredits?: number; role?: string }) =>
    request<AdminUserSummary>(`/api/admin/users/${userId}`, {
      method: "PUT",
      body: JSON.stringify(payload),
    }),

  getMagicHourAccountCredits: () => request<Record<string, unknown>>("/api/admin/magichour/credits"),

  getMagicHourKeyStatus: () => request<{ maskedActiveKey: string }>("/api/admin/magichour/key-status"),

  rotateMagicHourKey: (apiKey?: string, backupApiKey?: string) =>
    request<{ status: string; maskedActiveKey: string }>("/api/admin/magichour/rotate-key", {
      method: "POST",
      body: JSON.stringify(apiKey ? { apiKey, backupApiKey } : {}),
    }),

  getServerMagicHourKeys: () =>
    request<{ count: number; keys: ServerMagicHourKey[] }>("/api/admin/magichour/keys"),

  deployMagicHourKeys: (keys: string[]) =>
    request<{ status: string; persistedToDisk: boolean; keyCount: number; maskedActiveKey: string }>(
      "/api/admin/magichour/keys/deploy",
      {
        method: "POST",
        body: JSON.stringify({ keys }),
      }
    ),

  getAdminAnalytics: () => request<AdminAnalytics>("/api/admin/magichour/analytics"),
};
