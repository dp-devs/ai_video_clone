import type { Metadata } from "next";
import "./globals.css";
import Navbar from "@/components/Navbar";

export const metadata: Metadata = {
  title: "MagicHour AI Studio | Text-to-Video Generation",
  description: "Generate cinematic AI videos from text prompts powered by Spring Boot & Magic Hour AI.",
};

export default function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return (
    <html lang="en" className="dark">
      <body className="min-h-screen bg-obsidian text-slate-100 antialiased selection:bg-violet-500/30 selection:text-violet-200">
        <div className="fixed inset-0 -z-10 bg-hero-glow pointer-events-none" />
        <Navbar />
        <main className="pt-20 pb-16">{children}</main>
      </body>
    </html>
  );
}
