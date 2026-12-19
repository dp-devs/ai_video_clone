"use client";

import { useCallback, useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { motion } from "framer-motion";
import { Shield, BarChart3, KeyRound, Users, RefreshCw, Activity } from "lucide-react";
import {
  AdminAnalytics,
  AdminUserSummary,
  api,
  getRole,
  getToken,
  MagicHourCreditsSummary,
  ServerMagicHourKey,
} from "@/lib/api";
import AdminAnalyticsTab from "@/components/admin/AdminAnalyticsTab";
import AdminKeysTab from "@/components/admin/AdminKeysTab";
import AdminUsersTab from "@/components/admin/AdminUsersTab";
import AdminHealthTab from "@/components/admin/AdminHealthTab";

type TabId = "analytics" | "keys" | "users" | "health";

const TABS: { id: TabId; label: string; icon: React.ReactNode }[] = [
  { id: "analytics", label: "Analytics", icon: <BarChart3 className="w-4 h-4" /> },
  { id: "keys", label: "Magic Hour Keys", icon: <KeyRound className="w-4 h-4" /> },
  { id: "users", label: "Users & Credits", icon: <Users className="w-4 h-4" /> },
  { id: "health", label: "System Health", icon: <Activity className="w-4 h-4" /> },
];

export default function AdminPage() {
  const router = useRouter();
  const [activeTab, setActiveTab] = useState<TabId>("analytics");
  const [users, setUsers] = useState<AdminUserSummary[]>([]);
  const [serverKeys, setServerKeys] = useState<ServerMagicHourKey[]>([]);
  const [mhCredits, setMhCredits] = useState<MagicHourCreditsSummary | null>(null);
  const [analytics, setAnalytics] = useState<AdminAnalytics | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const loadAll = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [userList, keysResp, creditsResp, analyticsResp] = await Promise.all([
        api.getAllUsersAdmin(),
        api.getServerMagicHourKeys(),
        api.getMagicHourAccountCredits(),
        api.getAdminAnalytics(),
      ]);
      setUsers(userList);
      setServerKeys(keysResp.keys);
      setMhCredits(creditsResp as unknown as MagicHourCreditsSummary);
      setAnalytics(analyticsResp);
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : "Failed to load admin panel data");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (!getToken() || getRole() !== "ADMIN") {
      router.push("/studio");
      return;
    }
    loadAll();
  }, [router, loadAll]);

  return (
    <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 pt-6 space-y-6">
      <motion.div
        initial={{ opacity: 0, y: 12 }}
        animate={{ opacity: 1, y: 0 }}
        className="flex flex-col sm:flex-row sm:items-center justify-between gap-4"
      >
        <div>
          <h1 className="text-2xl sm:text-3xl font-extrabold text-white flex items-center gap-2.5">
            <Shield className="w-7 h-7 text-amber-400" />
            <span>Admin Control Panel</span>
          </h1>
          <p className="text-sm text-slate-400 mt-1">
            Platform analytics, live Magic Hour key deployment, user management, and live microservice health.
          </p>
        </div>

        <button
          onClick={loadAll}
          disabled={loading}
          className="self-start sm:self-auto px-4 py-2 rounded-xl bg-surface border border-white/10 text-xs font-semibold text-slate-200 hover:border-white/25 flex items-center gap-2"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${loading ? "animate-spin" : ""}`} />
          <span>Refresh</span>
        </button>
      </motion.div>

      <div className="flex gap-2 overflow-x-auto pb-1">
        {TABS.map((tab) => (
          <button
            key={tab.id}
            onClick={() => setActiveTab(tab.id)}
            className={`px-4 py-2.5 rounded-xl text-xs sm:text-sm font-semibold flex items-center gap-2 whitespace-nowrap transition-all ${
              activeTab === tab.id
                ? "bg-gradient-to-r from-violet-600 to-cyan-500 text-white shadow-lg shadow-violet-600/25"
                : "bg-surface text-slate-400 border border-white/10 hover:text-white"
            }`}
          >
            {tab.icon}
            <span>{tab.label}</span>
          </button>
        ))}
      </div>

      {error && (
        <div className="p-4 rounded-2xl bg-rose-500/15 border border-rose-500/40 text-rose-300 text-sm">
          {error}
        </div>
      )}

      {activeTab === "analytics" && (
        <AdminAnalyticsTab users={users} analytics={analytics} mhCredits={mhCredits} />
      )}
      {activeTab === "keys" && (
        <AdminKeysTab serverKeys={serverKeys} mhCredits={mhCredits} onDeployed={loadAll} />
      )}
      {activeTab === "users" && (
        <AdminUsersTab users={users} onUpdated={loadAll} />
      )}
      {activeTab === "health" && <AdminHealthTab />}
    </div>
  );
}
