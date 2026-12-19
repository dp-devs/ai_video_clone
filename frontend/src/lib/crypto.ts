import CryptoJS from "crypto-js";
import { APP_CONFIG } from "./config";

function normalizeKey32(key: string): string {
  return key.padEnd(32, "0").slice(0, 32);
}

/**
 * Encrypts a plaintext password using AES-256-CBC with a random 16-byte IV.
 * Works reliably over both HTTP and HTTPS without requiring window.crypto.subtle.
 */
export function encryptPassword(plainPassword: string): {
  encryptedPassword: string;
  iv: string;
} {
  const key = CryptoJS.enc.Utf8.parse(normalizeKey32(APP_CONFIG.authEncryptionKey));
  const iv = CryptoJS.lib.WordArray.random(16);

  const encrypted = CryptoJS.AES.encrypt(plainPassword, key, {
    iv,
    mode: CryptoJS.mode.CBC,
    padding: CryptoJS.pad.Pkcs7,
  });

  return {
    encryptedPassword: encrypted.ciphertext.toString(CryptoJS.enc.Base64),
    iv: iv.toString(CryptoJS.enc.Base64),
  };
}
