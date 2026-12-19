#!/usr/bin/env bash
set -euo pipefail

if [ -z "${1:-}" ]; then
  echo "Usage: ./rotate-magichour-key.sh <NEW_MAGIC_HOUR_API_KEY>"
  exit 1
fi

NEW_KEY="$1"
ENV_FILE="/home/digiprayas/ai-video.env"
OLD_KEY=$(grep '^MAGIC_HOUR_API_KEY=' "$ENV_FILE" | cut -d'=' -f2- || true)

grep -v '^MAGIC_HOUR_API_KEY' "$ENV_FILE" > "${ENV_FILE}.tmp" || true
{
  echo "MAGIC_HOUR_API_KEY=${NEW_KEY}"
  echo "MAGIC_HOUR_API_KEY_BACKUP=${OLD_KEY}"
} >> "${ENV_FILE}.tmp"

mv "${ENV_FILE}.tmp" "$ENV_FILE"
chmod 600 "$ENV_FILE"
echo "Rotated MAGIC_HOUR_API_KEY live (old key kept as backup until revoked in Magic Hour dashboard)."
