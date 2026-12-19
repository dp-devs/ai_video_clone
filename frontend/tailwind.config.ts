import type { Config } from "tailwindcss";

const config: Config = {
  content: [
    "./src/pages/**/*.{js,ts,jsx,tsx,mdx}",
    "./src/components/**/*.{js,ts,jsx,tsx,mdx}",
    "./src/app/**/*.{js,ts,jsx,tsx,mdx}",
  ],
  theme: {
    extend: {
      colors: {
        obsidian: "#07080F",
        surface: "#0F111E",
        card: "#15182B",
      },
      backgroundImage: {
        "hero-glow": "radial-gradient(circle at 50% 0%, rgba(124, 58, 237, 0.25), rgba(6, 182, 212, 0.08) 45%, transparent 75%)",
      },
    },
  },
  plugins: [],
};
export default config;
