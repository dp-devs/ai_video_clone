"use client";

import { useEffect, useState } from "react";
import { api, MagicHourCreditsSummary, ServerMagicHourKey } from "@/lib/api";
import {
  KeyRound,
  Plus,
  Trash2,
  Rocket,
  Eye,
  EyeOff,
  RotateCcw,
  Copy,
  Check,
} from "lucide-react";

interface Props {
  serverKeys: ServerMagicHourKey[];
  mhCredits: MagicHourCreditsSummary | null;
  onDeployed: () => Promise<void>;
}

export default function AdminKeysTab({ serverKeys, mhCredits, onDeployed }: Props) {
  const [draftKeys, setDraftKeys] = useState<string[]>([]);
  const [selectedIndices, setSelectedIndices] = useState<Set<number>>(new Set());
  // Keys are visible in full by default; toggling masks a key if desired
  const [maskedIndices, setMaskedIndices] = useState<Set<number>>(new Set());
  const [copiedIndex, setCopiedIndex] = useState<number | null>(null);
  const [newKeyInput, setNewKeyInput] = useState("");
  const [deploying, setDeploying] = useState(false);
  const [statusMsg, setStatusMsg] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    setDraftKeys(serverKeys.map((k) => k.key));
    setSelectedIndices(new Set());
    setMaskedIndices(new Set());
  }, [serverKeys]);

  const hasUnsavedChanges =
    draftKeys.length !== serverKeys.length ||
    draftKeys.some((k, i) => k.trim() !== (serverKeys[i]?.key ?? "").trim());

  const toggleSelect = (idx: number) => {
    const next = new Set(selectedIndices);
    if (next.has(idx)) next.delete(idx);
    else next.add(idx);
    setSelectedIndices(next);
  };

  const toggleSelectAll = () => {
    if (selectedIndices.size === draftKeys.length) {
      setSelectedIndices(new Set());
    } else {
      setSelectedIndices(new Set(draftKeys.map((_, i) => i)));
    }
  };

  const toggleMask = (idx: number) => {
    const next = new Set(maskedIndices);
    if (next.has(idx)) next.delete(idx);
    else next.add(idx);
    setMaskedIndices(next);
  };

  const handleCopy = async (keyVal: string, idx: number) => {
    try {
      await navigator.clipboard.writeText(keyVal);
      setCopiedIndex(idx);
      setTimeout(() => setCopiedIndex(null), 1500);
    } catch {
      // ignore clipboard errors on non-HTTPS contexts
    }
  };

  const handleAddKey = () => {
    const trimmed = newKeyInput.trim();
    if (!trimmed) return;
    setDraftKeys((prev) => [...prev, trimmed]);
    setNewKeyInput("");
    setStatusMsg(null);
    setError(null);
  };

  const handleDeleteSingle = (idx: number) => {
    setDraftKeys((prev) => prev.filter((_, i) => i !== idx));
    setSelectedIndices((prev) => {
      const next = new Set<number>();
      prev.forEach((i) => {
        if (i < idx) next.add(i);
        else if (i > idx) next.add(i - 1);
      });
      return next;
    });
    setStatusMsg(null);
    setError(null);
  };

  const handleBulkDelete = () => {
    if (selectedIndices.size === 0) return;
    setDraftKeys((prev) => prev.filter((_, i) => !selectedIndices.has(i)));
    setSelectedIndices(new Set());
    setStatusMsg(null);
    setError(null);
  };

  const handleDeploy = async () => {
    const cleaned = draftKeys.map((k) => k.trim()).filter(Boolean);
    setDeploying(true);
    setError(null);
    setStatusMsg(null);
    try {
      const res = await api.deployMagicHourKeys(cleaned);
      setStatusMsg(
        cleaned.length === 0
          ? `All keys removed and deployed (${res.persistedToDisk ? "saved to ai-video.env" : "in-memory"}).`
          : `Deployed ${res.keyCount} key(s) live on server${res.persistedToDisk ? " and saved to ai-video.env" : " (in-memory)"}.`
      );
      await onDeployed();
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : "Failed to deploy keys");
    } finally {
      setDeploying(false);
    }
  };

  return (
    <div className="p-5 sm:p-6 rounded-3xl bg-surface/90 border border-cyan-500/30 space-y-5">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div>
          <h2 className="text-base font-bold text-white flex items-center gap-2">
            <KeyRound className="w-5 h-5 text-cyan-400" />
            <span>Magic Hour API Keys ({draftKeys.length})</span>
          </h2>
          <p className="text-xs text-slate-400 mt-0.5">
            Full keys are displayed cleanly below. Edit, add, or delete any key (including a single key), then click Deploy Keys.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {selectedIndices.size > 0 && (
            <button
              type="button"
              onClick={handleBulkDelete}
              className="px-3.5 py-2 rounded-xl text-xs font-bold bg-rose-500/20 text-rose-300 border border-rose-500/40 hover:bg-rose-500/30 flex items-center gap-1.5"
            >
              <Trash2 className="w-3.5 h-3.5" />
              <span>Delete Selected ({selectedIndices.size})</span>
            </button>
          )}

          {hasUnsavedChanges && (
            <button
              type="button"
              onClick={() => {
                setDraftKeys(serverKeys.map((k) => k.key));
                setSelectedIndices(new Set());
                setError(null);
              }}
              className="px-3 py-2 rounded-xl text-xs font-semibold bg-card text-slate-300 border border-white/10 hover:text-white flex items-center gap-1.5"
            >
              <RotateCcw className="w-3.5 h-3.5" />
              <span>Reset</span>
            </button>
          )}

          <button
            type="button"
            onClick={handleDeploy}
            disabled={deploying}
            className="px-4 py-2 rounded-xl text-xs font-bold bg-gradient-to-r from-cyan-500 to-violet-600 text-white shadow-lg hover:opacity-95 disabled:opacity-50 flex items-center gap-1.5"
          >
            <Rocket className="w-4 h-4" />
            <span>{deploying ? "Deploying..." : hasUnsavedChanges ? "Deploy Keys *" : "Deploy Keys"}</span>
          </button>
        </div>
      </div>

      {error && (
        <div className="p-3 rounded-xl bg-rose-500/15 border border-rose-500/40 text-rose-300 text-xs">{error}</div>
      )}
      {statusMsg && (
        <div className="p-3 rounded-xl bg-emerald-500/15 border border-emerald-500/40 text-emerald-300 text-xs">
          {statusMsg}
        </div>
      )}

      {/* Add Key Row */}
      <div className="flex flex-col sm:flex-row gap-2">
        <input
          type="text"
          value={newKeyInput}
          onChange={(e) => setNewKeyInput(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === "Enter") {
              e.preventDefault();
              handleAddKey();
            }
          }}
          placeholder="Paste new Magic Hour API key (mhk_live_...)"
          className="flex-1 px-4 py-2.5 rounded-xl bg-card border border-white/10 text-xs text-white font-mono placeholder-slate-500 focus:outline-none focus:border-cyan-500"
        />
        <button
          type="button"
          onClick={handleAddKey}
          className="px-4 py-2.5 rounded-xl text-xs font-bold bg-emerald-500/20 text-emerald-300 border border-emerald-500/40 hover:bg-emerald-500/30 flex items-center justify-center gap-1.5"
        >
          <Plus className="w-4 h-4" />
          <span>Add Key</span>
        </button>
      </div>

      {/* Keys List */}
      <div className="space-y-2.5">
        {draftKeys.length > 0 && (
          <label className="inline-flex items-center gap-2 text-xs text-slate-400 cursor-pointer select-none px-1">
            <input
              type="checkbox"
              checked={selectedIndices.size === draftKeys.length && draftKeys.length > 0}
              onChange={toggleSelectAll}
              className="rounded border-white/20 bg-card accent-cyan-500"
            />
            <span>Select All ({draftKeys.length})</span>
          </label>
        )}

        {draftKeys.length === 0 ? (
          <div className="p-6 rounded-2xl bg-card/60 border border-dashed border-white/10 text-center text-xs text-slate-400">
            No keys in list. Add a key above and click <strong className="text-white">Deploy Keys</strong> to save.
          </div>
        ) : (
          draftKeys.map((keyVal, idx) => {
            const isMasked = maskedIndices.has(idx);
            const creditInfo = mhCredits?.keys?.[idx];
            return (
              <div
                key={idx}
                className="p-3 rounded-2xl bg-card border border-white/10 flex flex-col sm:flex-row sm:items-center gap-3"
              >
                <div className="flex items-center gap-3 flex-1 min-w-0">
                  <input
                    type="checkbox"
                    checked={selectedIndices.has(idx)}
                    onChange={() => toggleSelect(idx)}
                    className="rounded border-white/20 bg-obsidian accent-cyan-500 shrink-0"
                  />
                  <span className="text-[11px] font-mono text-slate-500 shrink-0">#{idx + 1}</span>
                  <input
                    type={isMasked ? "password" : "text"}
                    value={keyVal}
                    onChange={(e) => {
                      const next = [...draftKeys];
                      next[idx] = e.target.value;
                      setDraftKeys(next);
                    }}
                    className="w-full px-3 py-2 rounded-lg bg-obsidian border border-white/10 text-xs font-mono text-white focus:outline-none focus:border-cyan-500"
                  />
                </div>

                <div className="flex items-center justify-between sm:justify-end gap-2 shrink-0">
                  {creditInfo && !creditInfo.error && (
                    <span className="text-[11px] font-semibold px-2.5 py-1 rounded-full bg-cyan-500/15 text-cyan-300">
                      {creditInfo.credits ?? 0} cr
                    </span>
                  )}
                  <button
                    type="button"
                    onClick={() => handleCopy(keyVal, idx)}
                    className="p-2 rounded-lg bg-white/5 text-slate-300 hover:text-white"
                    title="Copy full key"
                  >
                    {copiedIndex === idx ? (
                      <Check className="w-3.5 h-3.5 text-emerald-400" />
                    ) : (
                      <Copy className="w-3.5 h-3.5" />
                    )}
                  </button>
                  <button
                    type="button"
                    onClick={() => toggleMask(idx)}
                    className="p-2 rounded-lg bg-white/5 text-slate-300 hover:text-white"
                    title={isMasked ? "Show full key" : "Hide key"}
                  >
                    {isMasked ? <Eye className="w-3.5 h-3.5" /> : <EyeOff className="w-3.5 h-3.5" />}
                  </button>
                  <button
                    type="button"
                    onClick={() => handleDeleteSingle(idx)}
                    className="p-2 rounded-lg bg-rose-500/10 text-rose-400 hover:bg-rose-500/20"
                    title="Delete key"
                  >
                    <Trash2 className="w-3.5 h-3.5" />
                  </button>
                </div>
              </div>
            );
          })
        )}
      </div>
    </div>
  );
}