"use client";

import { AdminAnalytics, AdminUserSummary, MagicHourCreditsSummary } from "@/lib/api";
import { Users, Film, Coins, KeyRound, CheckCircle2, AlertCircle, Clock, BarChart3 } from "lucide-react";

interface Props {
  users: AdminUserSummary[];
  analytics: AdminAnalytics | null;
  mhCredits: MagicHourCreditsSummary | null;
}

export default function AdminAnalyticsTab({ users, analytics, mhCredits }: Props) {
  const totalUserCreditsRemaining = users.reduce((sum, u) => sum + (u.remainingCredits || 0), 0);
  const totalUserCreditsUsed = users.reduce((sum, u) => sum + (u.totalCreditsUsed || 0), 0);
  const adminCount = users.filter((u) => u.role === "ADMIN").length;

  const totalJobs = analytics?.totalJobs ?? 0;
  const modelEntries = Object.entries(analytics?.byModel ?? {});
  const resEntries = Object.entries(analytics?.byResolution ?? {});

  return (
    <div className="space-y-6">
      {/* KPI Cards */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <div className="p-5 rounded-2xl bg-surface/90 border border-white/10">
          <div className="flex items-center justify-between text-slate-400 text-xs font-semibold uppercase">
            <span>Total Users</span>
            <Users className="w-4 h-4 text-violet-400" />
          </div>
          <div className="text-2xl font-extrabold text-white mt-2">{users.length}</div>
          <div className="text-xs text-slate-400 mt-1">{adminCount} Admin(s) • {users.length - adminCount} User(s)</div>
        </div>

        <div className="p-5 rounded-2xl bg-surface/90 border border-white/10">
          <div className="flex items-center justify-between text-slate-400 text-xs font-semibold uppercase">
            <span>Video Jobs</span>
            <Film className="w-4 h-4 text-cyan-400" />
          </div>
          <div className="text-2xl font-extrabold text-white mt-2">{totalJobs}</div>
          <div className="text-xs text-emerald-400 mt-1">
            {analytics?.successRate ?? 0}% success • {analytics?.activeJobs ?? 0} active
          </div>
        </div>

        <div className="p-5 rounded-2xl bg-surface/90 border border-white/10">
          <div className="flex items-center justify-between text-slate-400 text-xs font-semibold uppercase">
            <span>User Credits</span>
            <Coins className="w-4 h-4 text-amber-400" />
          </div>
          <div className="text-2xl font-extrabold text-white mt-2">{totalUserCreditsRemaining.toLocaleString()}</div>
          <div className="text-xs text-slate-400 mt-1">{totalUserCreditsUsed.toLocaleString()} total spent</div>
        </div>

        <div className="p-5 rounded-2xl bg-surface/90 border border-cyan-500/30">
          <div className="flex items-center justify-between text-slate-400 text-xs font-semibold uppercase">
            <span>Magic Hour Pool</span>
            <KeyRound className="w-4 h-4 text-emerald-400" />
          </div>
          <div className="text-2xl font-extrabold text-cyan-300 mt-2">
            {(mhCredits?.totalCombinedCredits ?? 0).toLocaleString()}
          </div>
          <div className="text-xs text-slate-400 mt-1">
            Across {mhCredits?.activeKeyCount ?? 0} server key(s)
          </div>
        </div>
      </div>

      {/* Breakdowns */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        {/* Model & Resolution Distribution */}
        <div className="p-6 rounded-3xl bg-surface/90 border border-white/10 space-y-5">
          <h3 className="text-sm font-bold text-white flex items-center gap-2">
            <BarChart3 className="w-4 h-4 text-violet-400" />
            <span>Usage Breakdown</span>
          </h3>

          <div className="space-y-3">
            <div className="text-xs font-semibold uppercase text-slate-400">By AI Model</div>
            {modelEntries.length === 0 ? (
              <p className="text-xs text-slate-500">No jobs recorded yet.</p>
            ) : (
              modelEntries.map(([model, count]) => {
                const pct = totalJobs > 0 ? Math.round((count * 100) / totalJobs) : 0;
                return (
                  <div key={model} className="space-y-1">
                    <div className="flex justify-between text-xs">
                      <span className="text-slate-200 font-medium">{model}</span>
                      <span className="text-slate-400">{count} ({pct}%)</span>
                    </div>
                    <div className="h-2 rounded-full bg-card overflow-hidden">
                      <div className="h-full bg-gradient-to-r from-violet-500 to-cyan-400" style={{ width: `${pct}%` }} />
                    </div>
                  </div>
                );
              })
            )}
          </div>

          <div className="space-y-3 pt-2 border-t border-white/10">
            <div className="text-xs font-semibold uppercase text-slate-400">By Resolution</div>
            <div className="flex flex-wrap gap-2">
              {resEntries.map(([res, count]) => (
                <span key={res} className="px-3 py-1.5 rounded-xl bg-card border border-white/10 text-xs text-slate-200">
                  <strong className="text-cyan-300">{res}</strong>: {count}
                </span>
              ))}
            </div>
          </div>
        </div>

        {/* Per-Key Magic Hour Credits */}
        <div className="p-6 rounded-3xl bg-surface/90 border border-white/10 space-y-4">
          <h3 className="text-sm font-bold text-white flex items-center gap-2">
            <KeyRound className="w-4 h-4 text-cyan-400" />
            <span>Magic Hour Key Health</span>
          </h3>
          <div className="space-y-2.5 max-h-64 overflow-y-auto pr-1">
            {(mhCredits?.keys ?? []).map((k, idx) => (
              <div key={idx} className="p-3 rounded-xl bg-card border border-white/10 flex items-center justify-between gap-2">
                <span className="font-mono text-xs text-slate-200">{k.key}</span>
                {k.error ? (
                  <span className="text-xs text-rose-400">Error</span>
                ) : (
                  <span className={`text-xs font-bold px-2.5 py-0.5 rounded-full ${
                    (k.credits ?? 0) >= 240
                      ? "bg-emerald-500/15 text-emerald-300"
                      : (k.credits ?? 0) > 0
                      ? "bg-amber-500/15 text-amber-300"
                      : "bg-rose-500/15 text-rose-300"
                  }`}>
                    {k.credits ?? 0} credits
                  </span>
                )}
              </div>
            ))}
          </div>
        </div>
      </div>

      {/* Recent Jobs */}
      <div className="p-6 rounded-3xl bg-surface/90 border border-white/10">
        <h3 className="text-sm font-bold text-white mb-4">Recent Generation Jobs</h3>
        <div className="overflow-x-auto">
          <table className="w-full text-left text-xs border-collapse">
            <thead>
              <tr className="border-b border-white/10 text-slate-400 uppercase">
                <th className="py-2.5 px-3">Job</th>
                <th className="py-2.5 px-3">User</th>
                <th className="py-2.5 px-3">Model / Res</th>
                <th className="py-2.5 px-3">Duration</th>
                <th className="py-2.5 px-3">Credits</th>
                <th className="py-2.5 px-3">Status</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-white/5">
              {(analytics?.recentJobs ?? []).map((j) => (
                <tr key={j.id} className="hover:bg-white/[0.02]">
                  <td className="py-2.5 px-3 text-white font-medium">#{j.id} {j.name}</td>
                  <td className="py-2.5 px-3 text-slate-400">User #{j.userId}</td>
                  <td className="py-2.5 px-3 text-slate-300">{j.model} • {j.resolution}</td>
                  <td className="py-2.5 px-3 text-slate-300">{j.durationSeconds}s</td>
                  <td className="py-2.5 px-3 text-amber-300 font-semibold">{j.creditsCharged}</td>
                  <td className="py-2.5 px-3">
                    <span className={`inline-flex items-center gap-1 px-2 py-0.5 rounded-full font-semibold ${
                      j.status === "COMPLETE"
                        ? "bg-emerald-500/15 text-emerald-300"
                        : j.status === "FAILED"
                        ? "bg-rose-500/15 text-rose-300"
                        : "bg-amber-500/15 text-amber-300"
                    }`}>
                      {j.status === "COMPLETE" && <CheckCircle2 className="w-3 h-3" />}
                      {j.status === "FAILED" && <AlertCircle className="w-3 h-3" />}
                      {j.status !== "COMPLETE" && j.status !== "FAILED" && <Clock className="w-3 h-3" />}
                      {j.status}
                    </span>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}