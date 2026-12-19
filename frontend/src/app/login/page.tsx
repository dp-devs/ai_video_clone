"use client";

import { useEffect, useRef, useState } from "react";
import Script from "next/script";
import { useRouter } from "next/navigation";
import { motion, AnimatePresence } from "framer-motion";
import { Mail, Lock, Shield, LogIn, ArrowRight, Sparkles } from "lucide-react";
import { api, saveAuth } from "@/lib/api";
import { APP_CONFIG } from "@/lib/config";

declare global {
  interface Window {
    google?: {
      accounts: {
        id: {
          initialize: (cfg: {
            client_id: string;
            callback: (resp: { credential: string }) => void;
          }) => void;
          renderButton: (
            el: HTMLElement,
            opts: Record<string, string | number>
          ) => void;
        };
      };
    };
  }
}

export default function LoginPage() {
  const router = useRouter();
  const googleBtnRef = useRef<HTMLDivElement | null>(null);
  const [gsiReady, setGsiReady] = useState(false);

  const [showAdminLogin, setShowAdminLogin] = useState(false);
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [loading, setLoading] = useState(false);
  const [loadingText, setLoadingText] = useState("Signing you in...");
  const [error, setError] = useState<string | null>(null);

  // Agar logout karke wapas aaye aur script pehle se loaded ho
  useEffect(() => {
    if (typeof window !== "undefined" && window.google?.accounts?.id) {
      setGsiReady(true);
    }
  }, []);

  useEffect(() => {
    if (!gsiReady || !window.google || !googleBtnRef.current || !APP_CONFIG.googleClientId) {
      return;
    }

    window.google.accounts.id.initialize({
      client_id: APP_CONFIG.googleClientId,
      callback: async (response: { credential: string }) => {
        setError(null);
        setLoadingText("Signing you in with Google...");
        setLoading(true);
        try {
          const resp = await api.googleLogin(response.credential);
          saveAuth(resp.token, resp.role, resp.email);
          setLoadingText("Opening MagicHour Studio...");
          router.replace("/studio");
        } catch (err: unknown) {
          setError(err instanceof Error ? err.message : "Google Sign-In failed");
          setLoading(false);
        }
      },
    });

    googleBtnRef.current.innerHTML = "";
    window.google.accounts.id.renderButton(googleBtnRef.current, {
      theme: "filled_black",
      size: "large",
      shape: "pill",
      text: "continue_with",
      width: 320,
    });
  }, [gsiReady, router]);

  const handleAdminSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setLoadingText("Verifying admin credentials...");
    setLoading(true);

    try {
      const resp = await api.login(email, password);
      saveAuth(resp.token, resp.role, resp.email || email);
      setLoadingText("Redirecting...");
      router.replace(resp.role === "ADMIN" ? "/admin" : "/studio");
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : "Invalid admin credentials");
      setLoading(false);
    }
  };

  return (
    <div className="max-w-md mx-auto px-4 pt-10 sm:pt-16">
      <Script
        src="https://accounts.google.com/gsi/client"
        strategy="afterInteractive"
        onReady={() => setGsiReady(true)}
      />

      {/* Full-screen Loading Spinner Overlay */}
      <AnimatePresence>
        {loading && (
          <motion.div
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.2 }}
            className="fixed inset-0 z-50 flex flex-col items-center justify-center bg-slate-950/90 backdrop-blur-md"
          >
            <div className="relative flex items-center justify-center">
              {/* Outer glow */}
              <div className="absolute h-20 w-20 rounded-full bg-gradient-to-tr from-violet-600/30 to-cyan-500/30 blur-xl animate-pulse" />
              {/* Track ring */}
              <div className="h-16 w-16 rounded-full border-4 border-white/10" />
              {/* Spinning gradient ring */}
              <div className="absolute h-16 w-16 animate-spin rounded-full border-4 border-transparent border-t-violet-500 border-r-cyan-400" />
              {/* Center icon */}
              <Sparkles className="absolute w-6 h-6 text-cyan-400 animate-pulse" />
            </div>

            <p className="mt-6 text-base font-semibold text-white tracking-wide">
              {loadingText}
            </p>
            <p className="mt-1.5 text-xs text-slate-400">
              Please wait a moment
            </p>
          </motion.div>
        )}
      </AnimatePresence>

      <motion.div
        initial={{ opacity: 0, scale: 0.96, y: 20 }}
        animate={{ opacity: 1, scale: 1, y: 0 }}
        transition={{ duration: 0.4 }}
        className="p-8 rounded-3xl bg-surface/90 border border-white/10 backdrop-blur-xl shadow-2xl space-y-6"
      >
        <div className="text-center">
          <div className="w-12 h-12 rounded-2xl bg-gradient-to-tr from-violet-600 to-cyan-500 flex items-center justify-center mx-auto mb-4 shadow-lg shadow-violet-600/30">
            <Sparkles className="w-6 h-6 text-white" />
          </div>
          <h1 className="text-2xl font-bold text-white">Sign In to MagicHour Studio</h1>
          <p className="text-sm text-slate-400 mt-1.5">
            Continue with Google — new accounts receive{" "}
            <span className="text-cyan-400 font-semibold">400 free credits</span>
          </p>
        </div>

        {error && (
          <div className="p-3.5 rounded-xl bg-rose-500/15 border border-rose-500/40 text-rose-300 text-sm">
            {error}
          </div>
        )}

        <div className="flex flex-col items-center gap-3">
          {APP_CONFIG.googleClientId ? (
            <div ref={googleBtnRef} className="min-h-[44px] flex items-center justify-center" />
          ) : (
            <div className="w-full p-3.5 rounded-xl bg-amber-500/10 border border-amber-500/30 text-amber-300 text-xs text-center">
              Set <code className="font-mono">GOOGLE_CLIENT_ID</code> in your server{" "}
              <code className="font-mono">.env</code> file to enable Google Sign-In.
            </div>
          )}
        </div>

        <div className="pt-4 border-t border-white/10">
          <button
            type="button"
            onClick={() => setShowAdminLogin((v) => !v)}
            className="w-full text-xs text-slate-400 hover:text-amber-300 flex items-center justify-center gap-1.5 transition-colors"
          >
            <Shield className="w-3.5 h-3.5" />
            <span>{showAdminLogin ? "Hide Admin Login" : "Admin Sign In (Encrypted)"}</span>
          </button>

          {showAdminLogin && (
            <form onSubmit={handleAdminSubmit} className="mt-4 space-y-4">
              <div>
                <label className="block text-xs font-semibold uppercase tracking-wider text-slate-400 mb-1.5">
                  Admin Email
                </label>
                <div className="relative">
                  <Mail className="w-4 h-4 text-slate-500 absolute left-3.5 top-1/2 -translate-y-1/2" />
                  <input
                    type="email"
                    required
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    placeholder="admin@example.com"
                    className="w-full pl-10 pr-4 py-2.5 rounded-xl bg-card border border-white/10 text-white placeholder-slate-500 focus:outline-none focus:border-amber-400"
                  />
                </div>
              </div>

              <div>
                <label className="block text-xs font-semibold uppercase tracking-wider text-slate-400 mb-1.5">
                  Password (AES-256 Encrypted)
                </label>
                <div className="relative">
                  <Lock className="w-4 h-4 text-slate-500 absolute left-3.5 top-1/2 -translate-y-1/2" />
                  <input
                    type="password"
                    required
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    placeholder="••••••••"
                    className="w-full pl-10 pr-4 py-2.5 rounded-xl bg-card border border-white/10 text-white placeholder-slate-500 focus:outline-none focus:border-amber-400"
                  />
                </div>
              </div>

              <button
                disabled={loading}
                type="submit"
                className="w-full py-3 rounded-xl font-semibold text-white bg-gradient-to-r from-amber-500 to-orange-500 shadow-lg hover:opacity-95 disabled:opacity-50 flex items-center justify-center gap-2"
              >
                <LogIn className="w-4 h-4" />
                <span>{loading ? "Signing In..." : "Sign In as Admin"}</span>
                {!loading && <ArrowRight className="w-4 h-4" />}
              </button>
            </form>
          )}
        </div>
      </motion.div>
    </div>
  );
}