"use client";

import { useState } from "react";
import { AdminUserSummary, api } from "@/lib/api";
import { Users, Search, Coins, Save, PlusCircle } from "lucide-react";

interface Props {
  users: AdminUserSummary[];
  onUpdated: () => Promise<void>;
}

export default function AdminUsersTab({ users, onUpdated }: Props) {
  const [search, setSearch] = useState("");
  const [editingId, setEditingId] = useState<number | null>(null);
  const [editCredits, setEditCredits] = useState<number>(0);
  const [editRole, setEditRole] = useState<string>("USER");
  const [savingId, setSavingId] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);

  const filtered = users.filter(
    (u) =>
      u.email.toLowerCase().includes(search.toLowerCase()) ||
      String(u.id).includes(search) ||
      u.role.toLowerCase().includes(search.toLowerCase())
  );

  const startEdit = (u: AdminUserSummary) => {
    setEditingId(u.id);
    setEditCredits(u.remainingCredits);
    setEditRole(u.role);
    setError(null);
  };

  const handleSave = async (userId: number) => {
    setSavingId(userId);
    setError(null);
    try {
      await api.updateUserAdmin(userId, { remainingCredits: editCredits, role: editRole });
      setEditingId(null);
      await onUpdated();
      window.dispatchEvent(new Event("credits-updated"));
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : "Failed to update user");
    } finally {
      setSavingId(null);
    }
  };

  const handleQuickAdd = async (userId: number) => {
    setSavingId(userId);
    setError(null);
    try {
      await api.addCreditsAdmin(userId, 200);
      await onUpdated();
      window.dispatchEvent(new Event("credits-updated"));
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : "Failed to add credits");
    } finally {
      setSavingId(null);
    }
  };

  return (
    <div className="p-5 sm:p-6 rounded-3xl bg-surface/90 border border-white/10 space-y-5">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <h2 className="text-base font-bold text-white flex items-center gap-2">
          <Users className="w-5 h-5 text-violet-400" />
          <span>Users &amp; Credits ({filtered.length})</span>
        </h2>

        <div className="relative w-full sm:w-72">
          <Search className="w-4 h-4 text-slate-500 absolute left-3 top-1/2 -translate-y-1/2" />
          <input
            type="text"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Search by ID, email, or role..."
            className="w-full pl-9 pr-3 py-2 rounded-xl bg-card border border-white/10 text-xs text-white placeholder-slate-500 focus:outline-none focus:border-violet-500"
          />
        </div>
      </div>

      {error && (
        <div className="p-3 rounded-xl bg-rose-500/15 border border-rose-500/40 text-rose-300 text-xs">{error}</div>
      )}

      <div className="overflow-x-auto">
        <table className="w-full text-left border-collapse text-sm">
          <thead>
            <tr className="border-b border-white/10 text-xs uppercase text-slate-400">
              <th className="py-3 px-3">ID</th>
              <th className="py-3 px-3">Email</th>
              <th className="py-3 px-3">Role</th>
              <th className="py-3 px-3">Credits</th>
              <th className="py-3 px-3">Used</th>
              <th className="py-3 px-3 text-right">Actions</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-white/5">
            {filtered.map((u) => {
              const isEditing = editingId === u.id;
              return (
                <tr key={u.id} className="hover:bg-white/[0.02]">
                  <td className="py-3 px-3 text-slate-400">#{u.id}</td>
                  <td className="py-3 px-3 font-medium text-white break-all">{u.email}</td>
                  <td className="py-3 px-3">
                    {isEditing ? (
                      <select
                        value={editRole}
                        onChange={(e) => setEditRole(e.target.value)}
                        className="px-2.5 py-1 rounded-lg bg-obsidian border border-white/20 text-xs text-white"
                      >
                        <option value="USER">USER</option>
                        <option value="ADMIN">ADMIN</option>
                      </select>
                    ) : (
                      <span
                        className={`px-2.5 py-0.5 rounded-full text-xs font-semibold ${
                          u.role === "ADMIN"
                            ? "bg-amber-500/20 text-amber-300"
                            : "bg-violet-500/20 text-violet-300"
                        }`}
                      >
                        {u.role}
                      </span>
                    )}
                  </td>
                  <td className="py-3 px-3">
                    {isEditing ? (
                      <input
                        type="number"
                        min={0}
                        value={editCredits}
                        onChange={(e) => setEditCredits(Number(e.target.value))}
                        className="w-24 px-2.5 py-1 rounded-lg bg-obsidian border border-cyan-500/50 text-xs text-cyan-300 font-bold"
                      />
                    ) : (
                      <span className="font-bold text-cyan-300 inline-flex items-center gap-1">
                        <Coins className="w-3.5 h-3.5 text-amber-400" />
                        {u.remainingCredits}
                      </span>
                    )}
                  </td>
                  <td className="py-3 px-3 text-slate-400">{u.totalCreditsUsed}</td>
                  <td className="py-3 px-3 text-right">
                    <div className="inline-flex items-center gap-2">
                      {isEditing ? (
                        <>
                          <button
                            onClick={() => handleSave(u.id)}
                            disabled={savingId === u.id}
                            className="px-3 py-1.5 rounded-xl text-xs font-bold bg-cyan-500/20 text-cyan-300 border border-cyan-500/40 hover:bg-cyan-500/30 inline-flex items-center gap-1"
                          >
                            <Save className="w-3.5 h-3.5" />
                            <span>Save</span>
                          </button>
                          <button
                            onClick={() => setEditingId(null)}
                            className="px-2.5 py-1.5 rounded-xl text-xs text-slate-400 hover:text-white"
                          >
                            Cancel
                          </button>
                        </>
                      ) : (
                        <>
                          <button
                            onClick={() => startEdit(u)}
                            className="px-3 py-1.5 rounded-xl text-xs font-semibold bg-white/5 text-slate-200 border border-white/10 hover:bg-white/10"
                          >
                            Edit
                          </button>
                          <button
                            onClick={() => handleQuickAdd(u.id)}
                            disabled={savingId === u.id}
                            className="px-3 py-1.5 rounded-xl text-xs font-semibold bg-emerald-500/15 text-emerald-300 border border-emerald-500/30 hover:bg-emerald-500/25 inline-flex items-center gap-1"
                          >
                            <PlusCircle className="w-3.5 h-3.5" />
                            <span>+200</span>
                          </button>
                        </>
                      )}
                    </div>
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
    </div>
  );
}