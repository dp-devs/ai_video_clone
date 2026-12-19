"use client";

import { useEffect, useState } from "react";
import { Activity, CheckCircle2, XCircle, RefreshCw, ExternalLink } from "lucide-react";
import { api, SystemHealthResponse } from "@/lib/api";
import { APP_CONFIG } from "@/lib/config";

export default function AdminHealthTab() {
  const [health, setHealth] = useState<SystemHealthResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const checkHealth = async () => {
    setLoading(true);
    setError(null);
    try {
      const data = await api.getSystemHealth();
      setHealth(data);
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : "Failed to check service health");
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    checkHealth();
  }, []);

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3">
          <button
            onClick={checkHealth}
            disabled={loading}
            className="px-4 py-2.5 rounded-xl bg-gradient-to-r from-violet-600 to-cyan-500 text-white text-xs sm:text-sm font-semibold flex items-center gap-2 shadow-lg disabled:opacity-50"
          >
            <RefreshCw className={`w-4 h-4 ${loading ? "animate-spin" : ""}`} />
            <span>{loading ? "Checking Services..." : "Check All Services"}</span>
          </button>

          {health && (
            <span
              className={`px-3 py-1 rounded-full text-xs font-bold border ${
                health.overallStatus === "ALL_UP"
                  ? "bg-emerald-500/15 border-emerald-500/40 text-emerald-300"
                  : health.overallStatus === "CORE_UP"
                  ? "bg-amber-500/15 border-amber-500/40 text-amber-300"
                  : "bg-rose-500/15 border-rose-500/40 text-rose-300"
              }`}
            >
              {health.overallStatus === "ALL_UP"
                ? "All Services Operational"
                : health.overallStatus === "CORE_UP"
                ? "Core Services UP (Logging Degraded)"
                : "Service Outage Detected"}
            </span>
          )}
        </div>

        <a
          href={APP_CONFIG.kibanaUrl}
          target="_blank"
          rel="noreferrer"
          className="px-4 py-2.5 rounded-xl bg-surface border border-white/10 hover:border-cyan-400/50 text-cyan-300 text-xs sm:text-sm font-semibold flex items-center gap-2 transition-colors"
        >
          <Activity className="w-4 h-4" />
          <span>Open Kibana Logs ({APP_CONFIG.serverIp}:5601)</span>
          <ExternalLink className="w-3.5 h-3.5" />
        </a>
      </div>

      {error && (
        <div className="p-4 rounded-2xl bg-rose-500/15 border border-rose-500/40 text-rose-300 text-sm">
          {error}
        </div>
      )}

      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
        {health?.services.map((svc) => (
          <div
            key={svc.name}
            className="p-4 rounded-2xl bg-surface border border-white/10 flex items-center justify-between gap-3"
          >
            <div className="min-w-0">
              <div className="text-sm font-bold text-white truncate">{svc.name}</div>
              <div className="text-xs text-slate-400 mt-0.5">
                {svc.category.toUpperCase()} • {svc.responseTimeMs} ms
              </div>
              {svc.detail && (
                <div className="text-[11px] text-rose-400 mt-1 truncate" title={svc.detail}>
                  {svc.detail}
                </div>
              )}
            </div>

            {svc.status === "UP" ? (
              <span className="shrink-0 inline-flex items-center gap-1 px-2.5 py-1 rounded-full bg-emerald-500/15 border border-emerald-500/30 text-emerald-300 text-xs font-bold">
                <CheckCircle2 className="w-3.5 h-3.5" /> UP
              </span>
            ) : (
              <span className="shrink-0 inline-flex items-center gap-1 px-2.5 py-1 rounded-full bg-rose-500/15 border border-rose-500/30 text-rose-300 text-xs font-bold">
                <XCircle className="w-3.5 h-3.5" /> DOWN
              </span>
            )}
          </div>
        ))}
      </div>
    </div>
  );
}
