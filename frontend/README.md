# MagicHour Studio — Next.js Frontend

Modern, responsive AI Video Generation Studio built with **Next.js 14 (App Router)**, **TypeScript**, **Tailwind CSS**, and **Framer Motion**, wired directly to your Spring Boot API Gateway (`http://localhost:8080`).

## Features
- **Landing & Studio Showcase (`/`)**: Interactive animated hero and quick entry points.
- **Register & Login (`/register`, `/login`)**: Account creation (with 400 free starter credits) and JWT authentication stored in `localStorage`.
- **AI Video Generation Studio (`/studio`)**:
  - Live credit balance pill (`GET /api/credits/balance`).
  - Prompt composer with free-tier model selector (`ltx-2.5`, `wan-2.2`, `minimax-h3`), aspect ratio (`16:9`, `9:16`, `1:1`), duration (`3s–10s`), resolution (`480p`), and audio toggle.
  - Real-time credit cost estimator (`24 credits/sec`).
  - Automatic background polling (`GET /api/videos/generate/my-jobs`) with animated progress states (`QUEUED` -> `RENDERING` -> `COMPLETE`).
  - **Saved Videos Gallery & Direct `.mp4` Download** (`GET /api/videos/saved` and authenticated blob download from `GET /api/videos/saved/{id}/download`).
- **Admin Dashboard (`/admin`)**: View all users' remaining credits (`GET /api/admin/users`), top up credits, and inspect live Magic Hour API credits (`GET /api/admin/magichour/credits`).

## Quick Start
```bash
npm install
npm run dev
```
Open `http://localhost:3000` in your browser.
