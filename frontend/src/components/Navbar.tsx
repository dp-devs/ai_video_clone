"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { motion } from "framer-motion";
import { Film, Sparkles, LogOut, Shield, LogIn, Coins } from "lucide-react";
import { api, clearAuth, getRole, getToken } from "@/lib/api";

export default function Navbar() {
  const pathname = usePathname();
  const router = useRouter();
  const [loggedIn, setLoggedIn] = useState(false);
  const [role, setRole] = useState<string | null>(null);
  const [credits, setCredits] = useState<number | null>(null);

  const syncAuth = async () => {
    const token = getToken();
    const currentRole = getRole();
    setLoggedIn(!!token);
    setRole(currentRole);

    if (token) {
      try {
        const bal = await api.getBalance();
        setCredits(bal.remainingCredits);
      } catch {
        setCredits(null);
      }
    } else {
      setCredits(null);
    }
  };

  useEffect(() => {
    syncAuth();
    window.addEventListener("auth-changed", syncAuth);
    window.addEventListener("credits-updated", syncAuth);
    return () => {
      window.removeEventListener("auth-changed", syncAuth);
      window.removeEventListener("credits-updated", syncAuth);
    };
  }, [pathname]);

  const handleLogout = () => {
    clearAuth();
    router.push("/login");
  };

  return (
    <motion.header
      initial={{ y: -24, opacity: 0 }}
      animate={{ y: 0, opacity: 1 }}
      transition={{ duration: 0.45, ease: "easeOut" }}
      className="fixed top-0 inset-x-0 z-50 border-b border-white/10 bg-obsidian/75 backdrop-blur-xl"
    >
      <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 h-16 flex items-center justify-between">
        <Link href="/" className="flex items-center gap-2.5 group">
          <div className="w-9 h-9 rounded-xl bg-gradient-to-tr from-violet-600 to-cyan-500 flex items-center justify-center shadow-lg shadow-violet-600/30 group-hover:scale-105 transition-transform">
            <Film className="w-5 h-5 text-white" />
          </div>
          <span className="font-bold text-lg tracking-tight bg-gradient-to-r from-white via-slate-200 to-cyan-300 bg-clip-text text-transparent">
            MagicHour Studio
          </span>
        </Link>

        <nav className="flex items-center gap-2 sm:gap-4">
          {loggedIn ? (
            <>
              <Link
                href="/studio"
                className={`px-3.5 py-2 rounded-xl text-sm font-medium flex items-center gap-2 transition-all ${
                  pathname === "/studio"
                    ? "bg-violet-600/20 text-violet-300 border border-violet-500/40"
                    : "text-slate-300 hover:text-white hover:bg-white/5"
                }`}
              >
                <Sparkles className="w-4 h-4 text-cyan-400" />
                <span>Video Studio</span>
              </Link>

              {role === "ADMIN" && (
                <Link
                  href="/admin"
                  className={`px-3.5 py-2 rounded-xl text-sm font-medium flex items-center gap-2 transition-all ${
                    pathname === "/admin"
                      ? "bg-amber-500/20 text-amber-300 border border-amber-500/40"
                      : "text-slate-300 hover:text-white hover:bg-white/5"
                  }`}
                >
                  <Shield className="w-4 h-4 text-amber-400" />
                  <span className="hidden sm:inline">Admin</span>
                </Link>
              )}

              {credits !== null && (
                <div className="hidden md:flex items-center gap-1.5 px-3 py-1.5 rounded-full bg-surface border border-cyan-500/30 text-xs font-semibold text-cyan-300">
                  <Coins className="w-3.5 h-3.5 text-amber-400" />
                  <span>{credits} Credits</span>
                </div>
              )}

              <button
                onClick={handleLogout}
                className="px-3 py-2 rounded-xl text-sm font-medium text-slate-400 hover:text-rose-400 hover:bg-rose-500/10 transition-colors flex items-center gap-1.5"
                title="Logout"
              >
                <LogOut className="w-4 h-4" />
                <span className="hidden sm:inline">Logout</span>
              </button>
            </>
          ) : (
            <Link
              href="/login"
              className="px-4 py-2 rounded-xl text-sm font-semibold bg-gradient-to-r from-violet-600 to-cyan-500 text-white shadow-lg shadow-violet-600/25 hover:opacity-95 transition-all flex items-center gap-1.5"
            >
              <LogIn className="w-4 h-4" />
              <span>Sign In with Google</span>
            </Link>
          )}
        </nav>
      </div>
    </motion.header>
  );
}
