FROM node:22-alpine AS builder
WORKDIR /app

ARG NEXT_PUBLIC_SERVER_IP=153.79.248.181
ARG NEXT_PUBLIC_GOOGLE_CLIENT_ID=""
ARG NEXT_PUBLIC_AUTH_ENC_KEY=32CharSecretKeyForAesCbc256Bits!

ENV NEXT_PUBLIC_SERVER_IP=$NEXT_PUBLIC_SERVER_IP
ENV NEXT_PUBLIC_GOOGLE_CLIENT_ID=$NEXT_PUBLIC_GOOGLE_CLIENT_ID
ENV NEXT_PUBLIC_AUTH_ENC_KEY=$NEXT_PUBLIC_AUTH_ENC_KEY

COPY package*.json ./
RUN npm install --legacy-peer-deps
COPY . .
RUN mkdir -p public && npm run build

FROM node:22-alpine AS runner
WORKDIR /app
ENV NODE_ENV=production

COPY --from=builder /app/public ./public
COPY --from=builder /app/.next/standalone ./
COPY --from=builder /app/.next/static ./.next/static

EXPOSE 3000
CMD ["node", "server.js"]
