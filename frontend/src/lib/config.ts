export const SERVER_IP = process.env.NEXT_PUBLIC_SERVER_IP || "153.79.248.181";

export const APP_CONFIG = {
  serverIp: SERVER_IP,
  frontendUrl: `http://${SERVER_IP}:3000`,
  gatewayPublicUrl: `http://${SERVER_IP}:8080`,
  kibanaUrl: `http://${SERVER_IP}:5601`,
  googleClientId: process.env.NEXT_PUBLIC_GOOGLE_CLIENT_ID || "",
  authEncryptionKey:
    process.env.NEXT_PUBLIC_AUTH_ENC_KEY || "32CharSecretKeyForAesCbc256Bits!",
} as const;
