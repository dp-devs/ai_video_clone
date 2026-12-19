"use client";

import { useEffect, useRef, useState } from "react";
import Link from "next/link";
import { motion, AnimatePresence } from "framer-motion";
import {
  ArrowRight,
  ChevronRight,
  Clapperboard,
  Film,
  Heart,
  Layers,
  Sparkles,
  Volume2,
  Wand2,
  Clock,
} from "lucide-react";
import { getToken } from "@/lib/api";

interface HeroSlide {
  id: string;
  badgeTop: string;
  badgeSub: string;
  titleLine1: string;
  titleLine2: string;
  subtitle: string;
  ctaLabel: string;
  href: string;
  videoUrl: string;
  gradient: string;
}

const HERO_SLIDES: HeroSlide[] = [
  {
    id: "slide-1",
    badgeTop: "NEW",
    badgeSub: "RECOMMENDED",
    titleLine1: "Cinematic",
    titleLine2: "AI Video",
    subtitle: "Generate up to 5-minute chained videos with MiniMax H3",
    ctaLabel: "Try Studio Now",
    href: "/studio",
    videoUrl: "/videos/hero-1.mp4",
    gradient: "from-violet-950 via-indigo-950 to-slate-950",
  },
  {
    id: "slide-2",
    badgeTop: "FAST",
    badgeSub: "WITH AI AUDIO",
    titleLine1: "LTX 2.5",
    titleLine2: "Audio Sync",
    subtitle: "Create crisp 1080p clips with native synchronized sound",
    ctaLabel: "Generate With Audio",
    href: "/studio",
    videoUrl: "/videos/hero-2.mp4",
    gradient: "from-emerald-950 via-teal-950 to-slate-950",
  },
  {
    id: "slide-3",
    badgeTop: "HD",
    badgeSub: "MULTI-SCENE",
    titleLine1: "Wan 2.2",
    titleLine2: "Motion Pro",
    subtitle: "High-motion camera orbits and photorealistic lighting",
    ctaLabel: "Explore Wan 2.2",
    href: "/studio",
    videoUrl: "/videos/hero-3.mp4",
    gradient: "from-fuchsia-950 via-purple-950 to-slate-950",
  },
];

const START_HERE_CARDS = [
  {
    title: "Create a video",
    tags: ["From text", "Up to 5m"],
    href: "/studio",
    iconBg: "bg-violet-500/20 text-violet-300 border-violet-500/30",
    icon: <Clapperboard className="w-5 h-5" />,
    videoUrl: "/videos/clip-1.mp4",
    accent: "from-violet-600/30 via-fuchsia-600/20 to-slate-900",
  },
  {
    title: "Multi-minute chain",
    tags: ["MiniMax H3", "Auto-stitch"],
    href: "/studio",
    iconBg: "bg-emerald-500/20 text-emerald-300 border-emerald-500/30",
    icon: <Layers className="w-5 h-5" />,
    videoUrl: "/videos/clip-2.mp4",
    accent: "from-emerald-600/30 via-cyan-600/20 to-slate-900",
  },
  {
    title: "Synchronized AI audio",
    tags: ["LTX 2.5", "Sound FX"],
    href: "/studio",
    iconBg: "bg-fuchsia-500/20 text-fuchsia-300 border-fuchsia-500/30",
    icon: <Volume2 className="w-5 h-5" />,
    videoUrl: "/videos/clip-3.mp4",
    accent: "from-fuchsia-600/30 via-rose-600/20 to-slate-900",
  },
  {
    title: "Saved MP4 library",
    tags: ["Instant DL", "Cloud Archive"],
    href: "/studio",
    iconBg: "bg-amber-500/20 text-amber-300 border-amber-500/30",
    icon: <Film className="w-5 h-5" />,
    videoUrl: "/videos/clip-4.mp4",
    accent: "from-amber-600/30 via-orange-600/20 to-slate-900",
  },
];

const SPOTLIGHT_CARDS = [
  {
    badge: "NOW AVAILABLE",
    badgeColor: "bg-fuchsia-500 text-white",
    title: "MINIMAX H3",
    sub: "5-Min Chaining",
    videoUrl: "/videos/clip-1.mp4",
    bg: "from-fuchsia-900/70 via-purple-950 to-slate-950",
  },
  {
    badge: "FAST + AUDIO",
    badgeColor: "bg-violet-500 text-white",
    title: "LTX 2.5",
    sub: "Native Sound",
    videoUrl: "/videos/clip-2.mp4",
    bg: "from-violet-900/70 via-indigo-950 to-slate-950",
  },
  {
    badge: "CINEMATIC",
    badgeColor: "bg-cyan-500 text-slate-950",
    title: "WAN 2.2",
    sub: "Fluid Motion",
    videoUrl: "/videos/clip-3.mp4",
    bg: "from-cyan-900/70 via-sky-950 to-slate-950",
  },
  {
    badge: "NOW AVAILABLE",
    badgeColor: "bg-emerald-400 text-slate-950",
    title: "AD GENERATOR",
    sub: "Product Shots",
    videoUrl: "/videos/clip-4.mp4",
    bg: "from-emerald-900/70 via-teal-950 to-slate-950",
  },
  {
    badge: "HD 1080P",
    badgeColor: "bg-amber-400 text-slate-950",
    title: "STORY REELS",
    sub: "9:16 & 16:9",
    videoUrl: "/videos/clip-1.mp4",
    bg: "from-amber-900/70 via-orange-950 to-slate-950",
  },
  {
    badge: "NEW",
    badgeColor: "bg-lime-400 text-slate-950",
    title: "AI STUDIO",
    sub: "400 Free Credits",
    videoUrl: "/videos/clip-2.mp4",
    bg: "from-lime-900/70 via-emerald-950 to-slate-950",
  },
];

const POPULAR_TOOLS = [
  {
    id: "pop-1",
    topPick: true,
    title: "Text to Cinematic Video",
    desc: "Turn any prompt into high-motion 1080p video",
    duration: "5s – 5m",
    model: "minimax-h3",
    videoUrl: "/videos/clip-1.mp4",
    bg: "from-violet-900/60 via-slate-900 to-slate-950",
  },
  {
    id: "pop-2",
    topPick: false,
    title: "Product Commercial Orbit",
    desc: "Studio-lit 360° camera shots for ads & reels",
    duration: "8s – 30s",
    model: "wan-2.2",
    videoUrl: "/videos/clip-2.mp4",
    bg: "from-cyan-900/60 via-slate-900 to-slate-950",
  },
  {
    id: "pop-3",
    topPick: true,
    title: "Audio-Synced Storytelling",
    desc: "Generate visuals + matching ambient sound",
    duration: "5s – 60s",
    model: "ltx-2.5",
    videoUrl: "/videos/clip-3.mp4",
    bg: "from-fuchsia-900/60 via-slate-900 to-slate-950",
  },
  {
    id: "pop-4",
    topPick: false,
    title: "Multi-Scene Short Film",
    desc: "Auto-chained frames stitched via FFmpeg",
    duration: "1m – 5m",
    model: "minimax-h3",
    videoUrl: "/videos/clip-4.mp4",
    bg: "from-emerald-900/60 via-slate-900 to-slate-950",
  },
  {
    id: "pop-5",
    topPick: false,
    title: "Social Vertical Reels",
    desc: "9:16 ready-to-post MP4 clips with instant download",
    duration: "5s – 15s",
    model: "ltx-2.5",
    videoUrl: "/videos/clip-1.mp4",
    bg: "from-amber-900/60 via-slate-900 to-slate-950",
  },
];

function ViewportVideo({
  src,
  className = "",
  fallbackClass = "from-violet-950 via-slate-900 to-slate-950",
}: {
  src: string;
  className?: string;
  fallbackClass?: string;
}) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const [inView, setInView] = useState(false);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    const el = containerRef.current;
    if (!el) return;

    const observer = new IntersectionObserver(
      (entries) => {
        const visible = entries[0]?.isIntersecting ?? false;
        setInView(visible);
        const vid = videoRef.current;
        if (!vid || failed) return;

        if (visible) {
          vid.play().catch(() => {});
        } else {
          vid.pause();
        }
      },
      { threshold: 0.1 }
    );

    observer.observe(el);
    return () => observer.disconnect();
  }, [failed]);

  useEffect(() => {
    const vid = videoRef.current;
    if (!vid || failed) return;
    if (inView) {
      vid.play().catch(() => {});
    }
  }, [inView, failed]);

  return (
    <div
      ref={containerRef}
      className={`relative w-full h-full bg-gradient-to-br ${fallbackClass}`}
    >
      {!failed ? (
        <video
          ref={videoRef}
          src={src}
          loop
          muted
          playsInline
          preload="metadata"
          onError={() => setFailed(true)}
          className={`w-full h-full object-cover ${className}`}
        />
      ) : (
        <div className="w-full h-full flex items-center justify-center p-2 text-center">
          <span className="text-[10px] font-mono text-white/60 bg-black/40 px-2 py-0.5 rounded border border-white/10">
            Preview unavailable
          </span>
        </div>
      )}
    </div>
  );
}

export default function DashboardHomePage() {
  const [activeSlide, setActiveSlide] = useState(0);
  const [loggedIn, setLoggedIn] = useState(false);

  useEffect(() => {
    setLoggedIn(!!getToken());
  }, []);

  useEffect(() => {
    const timer = setInterval(() => {
      setActiveSlide((prev) => (prev + 1) % HERO_SLIDES.length);
    }, 8000);
    return () => clearInterval(timer);
  }, []);

  const currentHero = HERO_SLIDES[activeSlide];
  const targetRoute = loggedIn ? "/studio" : "/register";

  return (
    <div className="max-w-[1440px] mx-auto px-4 sm:px-6 lg:px-8 pt-4 space-y-8">
      {/* TOP HERO SPLIT */}
      <section className="grid grid-cols-1 lg:grid-cols-12 gap-5 items-stretch">
        <div className="lg:col-span-7 xl:col-span-8 relative rounded-3xl overflow-hidden bg-surface border border-white/10 min-h-[340px] sm:min-h-[410px] shadow-2xl">
          <AnimatePresence mode="wait">
            <motion.div
              key={currentHero.id}
              initial={{ opacity: 0.4 }}
              animate={{ opacity: 1 }}
              exit={{ opacity: 0.4 }}
              transition={{ duration: 0.35 }}
              className="absolute inset-0"
            >
              <ViewportVideo
                src={currentHero.videoUrl}
                fallbackClass={currentHero.gradient}
              />
              <div className="absolute inset-0 bg-gradient-to-r from-obsidian/90 via-obsidian/45 to-transparent" />
              <div className="absolute inset-0 bg-gradient-to-t from-obsidian/80 via-transparent to-transparent" />
            </motion.div>
          </AnimatePresence>

          <div className="relative z-10 h-full flex flex-col justify-between p-6 sm:p-9">
            <div className="space-y-4 max-w-md">
              <div className="flex flex-col items-start gap-1.5">
                <span className="px-2.5 py-0.5 rounded-md bg-lime-300 text-slate-950 text-[11px] font-black tracking-wider uppercase -rotate-2 shadow">
                  {currentHero.badgeTop}
                </span>
                <span className="px-3 py-0.5 rounded-md bg-emerald-300 text-slate-950 text-[11px] font-black tracking-wider uppercase -rotate-1 shadow">
                  {currentHero.badgeSub}
                </span>
              </div>

              <div className="space-y-0.5">
                <h1 className="text-4xl sm:text-5xl font-black tracking-tight text-white drop-shadow-md leading-none">
                  {currentHero.titleLine1}
                </h1>
                <div className="inline-block bg-white text-slate-950 px-3 py-1 rounded-xl text-3xl sm:text-5xl font-black tracking-tight leading-none shadow-lg">
                  {currentHero.titleLine2}
                </div>
              </div>

              <p className="text-sm sm:text-base text-slate-200 font-medium drop-shadow">
                {currentHero.subtitle}
              </p>

              <div className="pt-1 flex flex-wrap items-center gap-3">
                <Link
                  href={targetRoute}
                  className="inline-flex items-center gap-2 px-6 py-3 rounded-full bg-white text-slate-950 font-bold text-sm hover:bg-slate-100 hover:scale-[1.02] active:scale-[0.98] transition-all shadow-xl"
                >
                  <span>{currentHero.ctaLabel}</span>
                  <ArrowRight className="w-4 h-4" />
                </Link>
                {!loggedIn && (
                  <Link
                    href="/login"
                    className="inline-flex items-center gap-1.5 px-5 py-3 rounded-full bg-white/10 backdrop-blur-md border border-white/20 text-white font-semibold text-sm hover:bg-white/20 transition-all"
                  >
                    <span>Sign In</span>
                  </Link>
                )}
              </div>
            </div>

            <div className="flex items-center justify-center gap-2 pt-6">
              {HERO_SLIDES.map((s, idx) => (
                <button
                  key={s.id}
                  onClick={() => setActiveSlide(idx)}
                  aria-label={`Go to slide ${idx + 1}`}
                  className={`h-2 rounded-full transition-all ${
                    idx === activeSlide
                      ? "w-7 bg-white"
                      : "w-2 bg-white/40 hover:bg-white/70"
                  }`}
                />
              ))}
            </div>
          </div>
        </div>

        {/* RIGHT "START HERE" QUICK ACTIONS */}
        <div className="lg:col-span-5 xl:col-span-4 flex flex-col justify-between gap-3">
          <div className="flex items-center justify-between px-1">
            <h2 className="text-sm font-bold text-slate-200 tracking-wide">Start here</h2>
            <Link
              href={targetRoute}
              className="text-xs text-cyan-400 hover:underline font-medium flex items-center gap-1"
            >
              <Sparkles className="w-3.5 h-3.5" />
              <span>Open Studio</span>
            </Link>
          </div>

          <div className="flex flex-col gap-3 flex-1 justify-between">
            {START_HERE_CARDS.map((card, idx) => (
              <Link
                key={idx}
                href={loggedIn ? card.href : "/register"}
                className="group relative flex items-center justify-between gap-3 p-3 rounded-2xl bg-surface/95 border border-white/10 hover:border-violet-500/50 hover:bg-card/90 transition-all overflow-hidden"
              >
                <div className="flex items-center gap-3.5 z-10 min-w-0">
                  <div
                    className={`w-11 h-11 rounded-xl border flex items-center justify-center shrink-0 ${card.iconBg}`}
                  >
                    {card.icon}
                  </div>
                  <div className="min-w-0">
                    <div className="text-sm font-bold text-white group-hover:text-cyan-300 transition-colors truncate">
                      {card.title}
                    </div>
                    <div className="flex flex-wrap items-center gap-1.5 mt-1">
                      {card.tags.map((tag) => (
                        <span
                          key={tag}
                          className="text-[10px] font-semibold px-2 py-0.5 rounded-full bg-white/5 border border-white/10 text-slate-300"
                        >
                          {tag}
                        </span>
                      ))}
                    </div>
                  </div>
                </div>

                <div className="relative w-28 sm:w-32 h-16 rounded-xl overflow-hidden border border-white/10 shrink-0 bg-obsidian">
                  <ViewportVideo
                    src={card.videoUrl}
                    fallbackClass={card.accent}
                    className="group-hover:scale-110 transition-transform duration-500"
                  />
                  <div className="absolute right-1.5 top-1/2 -translate-y-1/2 w-6 h-6 rounded-full bg-obsidian/70 backdrop-blur-md flex items-center justify-center text-white group-hover:bg-violet-600 transition-colors">
                    <ChevronRight className="w-3.5 h-3.5" />
                  </div>
                </div>
              </Link>
            ))}
          </div>
        </div>
      </section>

      {/* MIDDLE SPOTLIGHT STRIP */}
      <section className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-3.5">
        {SPOTLIGHT_CARDS.map((item, idx) => (
          <Link
            key={idx}
            href={targetRoute}
            className="group relative h-28 sm:h-32 rounded-2xl overflow-hidden bg-surface border border-white/10 hover:border-cyan-400/60 transition-all shadow-lg"
          >
            <ViewportVideo
              src={item.videoUrl}
              fallbackClass={item.bg}
              className="group-hover:scale-110 transition-transform duration-500"
            />
            <div className="absolute inset-0 bg-gradient-to-t from-obsidian/90 via-obsidian/45 to-obsidian/20" />

            <div className="relative z-10 h-full p-3 flex flex-col justify-between">
              <span
                className={`self-start text-[9px] font-black uppercase tracking-wider px-2 py-0.5 rounded-md shadow ${item.badgeColor}`}
              >
                {item.badge}
              </span>
              <div>
                <div className="text-sm sm:text-base font-black tracking-tight text-white leading-tight drop-shadow">
                  {item.title}
                </div>
                <div className="text-[11px] text-slate-300 font-medium">{item.sub}</div>
              </div>
            </div>
          </Link>
        ))}
      </section>

      {/* BOTTOM SECTION: POPULAR TOOLS */}
      <section className="space-y-4 pb-6">
        <div className="flex items-center justify-between">
          <h2 className="text-lg sm:text-xl font-extrabold text-white flex items-center gap-2">
            <Wand2 className="w-5 h-5 text-violet-400" />
            <span>Popular Tools</span>
          </h2>
          <Link
            href={targetRoute}
            className="text-xs sm:text-sm font-semibold text-slate-400 hover:text-white flex items-center gap-1 transition-colors"
          >
            <span>See more</span>
            <ChevronRight className="w-4 h-4" />
          </Link>
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-4">
          {POPULAR_TOOLS.map((tool) => (
            <motion.div
              key={tool.id}
              whileHover={{ y: -3 }}
              className="group relative rounded-2xl overflow-hidden bg-surface border border-white/10 hover:border-violet-500/50 transition-all shadow-xl flex flex-col"
            >
              <div className="relative aspect-[4/3] bg-obsidian overflow-hidden">
                <ViewportVideo
                  src={tool.videoUrl}
                  fallbackClass={tool.bg}
                  className="group-hover:scale-105 transition-transform duration-500"
                />
                <div className="absolute inset-0 bg-gradient-to-t from-obsidian/80 via-transparent to-transparent" />

                {tool.topPick && (
                  <span className="absolute top-2.5 left-2.5 inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full bg-rose-500 text-white text-[10px] font-black uppercase tracking-wider shadow">
                    <Heart className="w-3 h-3 fill-white" />
                    <span>TOP PICK</span>
                  </span>
                )}

                <span className="absolute bottom-2 left-2.5 inline-flex items-center gap-1 px-2 py-0.5 rounded-md bg-obsidian/75 backdrop-blur text-[10px] font-semibold text-cyan-300 border border-white/10">
                  <Clock className="w-3 h-3" />
                  {tool.duration} • {tool.model}
                </span>
              </div>

              <Link
                href={targetRoute}
                className="p-3.5 flex-1 flex flex-col justify-between gap-2 hover:bg-white/[0.02]"
              >
                <div>
                  <h3 className="text-sm font-bold text-white group-hover:text-cyan-300 transition-colors">
                    {tool.title}
                  </h3>
                  <p className="text-xs text-slate-400 mt-1 line-clamp-2">{tool.desc}</p>
                </div>
                <div className="text-xs font-semibold text-violet-400 flex items-center gap-1 pt-1">
                  <span>Try in Studio</span>
                  <ArrowRight className="w-3.5 h-3.5 group-hover:translate-x-0.5 transition-transform" />
                </div>
              </Link>
            </motion.div>
          ))}
        </div>
      </section>
    </div>
  );
}