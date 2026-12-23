"use strict";

const crypto = require("crypto");
const nodemailer = require("nodemailer");

const SMTP_HOST = "smtp.gmail.com";
const SMTP_PORT = 465;
const DEFAULT_FRONTEND_URL = "https://resolveit-frontend-swart.vercel.app";
const DEFAULT_EXPIRY_MINUTES = 15;
const MAX_EXPIRY_MINUTES = 60;
const MAX_EMAIL_LENGTH = 254;
const EMAIL_PATTERN = /^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$/;
const TOKEN_PATTERN = /^[A-Za-z0-9_-]{32,128}$/;
const ALLOWED_FIELDS = new Set(["to", "verificationToken", "expiryMinutes", "type"]);

function jsonResponse(statusCode, body, extraHeaders) {
  return {
    statusCode,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      ...extraHeaders,
    },
    body: JSON.stringify(body),
  };
}

function getHeader(headers, name) {
  if (!headers || typeof headers !== "object") {
    return "";
  }
  const target = name.toLowerCase();
  for (const key of Object.keys(headers)) {
    if (key.toLowerCase() === target) {
      return String(headers[key] || "").trim();
    }
  }
  return "";
}

function extractProvidedSecret(headers) {
  const direct = getHeader(headers, "x-email-relay-secret");
  if (direct) {
    return direct;
  }
  const auth = getHeader(headers, "authorization");
  if (auth.toLowerCase().startsWith("bearer ")) {
    return auth.slice(7).trim();
  }
  return "";
}

function secretsMatch(expected, provided) {
  if (!expected || !provided) {
    return false;
  }
  const expectedDigest = crypto.createHash("sha256").update(expected, "utf8").digest();
  const providedDigest = crypto.createHash("sha256").update(provided, "utf8").digest();
  return crypto.timingSafeEqual(expectedDigest, providedDigest);
}

function normalizeBaseUrl(rawUrl) {
  const value = (rawUrl || DEFAULT_FRONTEND_URL).trim();
  let parsed;
  try {
    parsed = new URL(value);
  } catch (_) {
    return DEFAULT_FRONTEND_URL;
  }
  if (parsed.protocol !== "https:" && parsed.protocol !== "http:") {
    return DEFAULT_FRONTEND_URL;
  }
  return parsed.origin + parsed.pathname.replace(/\/+$/, "");
}

function validatePayload(rawBody) {
  if (!rawBody || typeof rawBody !== "string") {
    return { error: "Request body is required." };
  }

  let payload;
  try {
    payload = JSON.parse(rawBody);
  } catch (_) {
    return { error: "Request body must be valid JSON." };
  }

  if (!payload || typeof payload !== "object" || Array.isArray(payload)) {
    return { error: "Request body must be a JSON object." };
  }

  // Strictly disallow arbitrary relay fields (from, cc, bcc, subject, text, html, custom URLs, etc.).
  for (const key of Object.keys(payload)) {
    if (!ALLOWED_FIELDS.has(key)) {
      return { error: `Unsupported field: ${key}` };
    }
  }

  if (payload.type !== undefined && payload.type !== "verification") {
    return { error: "Only the fixed ResolveIT verification email template is permitted." };
  }

  const rawTo = typeof payload.to === "string" ? payload.to.trim().toLowerCase() : "";
  if (
    !rawTo ||
    rawTo.length > MAX_EMAIL_LENGTH ||
    /[\r\n,;<>]/.test(rawTo) ||
    !EMAIL_PATTERN.test(rawTo)
  ) {
    return { error: "A valid single recipient email address is required." };
  }

  const verificationToken =
    typeof payload.verificationToken === "string" ? payload.verificationToken.trim() : "";
  if (!TOKEN_PATTERN.test(verificationToken)) {
    return { error: "A valid verification token is required." };
  }

  let expiryMinutes = DEFAULT_EXPIRY_MINUTES;
  if (payload.expiryMinutes !== undefined) {
    const parsedExpiry = Number(payload.expiryMinutes);
    if (!Number.isInteger(parsedExpiry) || parsedExpiry < 1 || parsedExpiry > MAX_EXPIRY_MINUTES) {
      return { error: `expiryMinutes must be an integer between 1 and ${MAX_EXPIRY_MINUTES}.` };
    }
    expiryMinutes = parsedExpiry;
  }

  return {
    to: rawTo,
    verificationToken,
    expiryMinutes,
  };
}

function buildVerificationEmail(toEmail, verificationToken, expiryMinutes, frontendUrl) {
  const baseUrl = normalizeBaseUrl(frontendUrl);
  const encodedToken = encodeURIComponent(verificationToken);
  const encodedEmail = encodeURIComponent(toEmail);
  const verificationLink = `${baseUrl}/verify-email?token=${encodedToken}&email=${encodedEmail}`;

  const subject = "Email Verification - ResolveIT";
  const text =
    "Please verify your email by clicking the link below:\n\n" +
    `${verificationLink}\n\n` +
    "Click 'Verify Email' to complete your registration.\n" +
    `This verification link will expire in ${expiryMinutes} minutes.\n\n` +
    "If you did not request this verification, you can safely ignore this email.\n\n" +
    "Thank you,\nResolveIT Team";

  return { subject, text };
}

function createDefaultTransporter(gmailUser, gmailAppPassword) {
  return nodemailer.createTransport({
    host: SMTP_HOST,
    port: SMTP_PORT,
    secure: true,
    requireTLS: true,
    connectionTimeout: 8000,
    greetingTimeout: 8000,
    socketTimeout: 10000,
    tls: {
      minVersion: "TLSv1.2",
      rejectUnauthorized: true,
    },
    auth: {
      user: gmailUser,
      pass: gmailAppPassword,
    },
  });
}

function createHandler(dependencies) {
  const createTransportFn =
    (dependencies && dependencies.createTransporter) || createDefaultTransporter;

  return async function handler(event) {
    if (!event || event.httpMethod !== "POST") {
      return jsonResponse(
        405,
        { ok: false, error: "Method not allowed. Use POST." },
        { Allow: "POST" }
      );
    }

    const relaySecret = (process.env.EMAIL_RELAY_SECRET || "").trim();
    const gmailUser = (process.env.GMAIL_USERNAME || "").trim();
    const gmailAppPassword = (process.env.GMAIL_APP_PASSWORD || "").trim();

    if (!relaySecret || !gmailUser || !gmailAppPassword) {
      return jsonResponse(500, {
        ok: false,
        error: "Email relay server is not fully configured.",
      });
    }

    const providedSecret = extractProvidedSecret(event.headers);
    if (!secretsMatch(relaySecret, providedSecret)) {
      return jsonResponse(401, {
        ok: false,
        error: "Unauthorized.",
      });
    }

    const validated = validatePayload(event.body);
    if (validated.error) {
      return jsonResponse(400, {
        ok: false,
        error: validated.error,
      });
    }

    const { subject, text } = buildVerificationEmail(
      validated.to,
      validated.verificationToken,
      validated.expiryMinutes,
      process.env.FRONTEND_URL
    );

    const transporter = createTransportFn(gmailUser, gmailAppPassword);
    try {
      const info = await transporter.sendMail({
        from: { name: "ResolveIT", address: gmailUser },
        to: validated.to,
        subject,
        text,
      });

      return jsonResponse(200, {
        ok: true,
        accepted: true,
        messageId: info && typeof info.messageId === "string" ? info.messageId : null,
      });
    } catch (err) {
      // Never leak credentials, raw SMTP auth responses, or verification tokens in errors or logs.
      const errorCode =
        (err && typeof err.code === "string" && err.code) ||
        (err && Number.isInteger(err.responseCode) ? `SMTP_${err.responseCode}` : "SMTP_SEND_ERROR");
      console.error(`Verification email relay failed (${errorCode})`);
      return jsonResponse(502, {
        ok: false,
        accepted: false,
        errorCode,
        error: "Failed to deliver verification email through SMTP relay.",
      });
    } finally {
      if (transporter && typeof transporter.close === "function") {
        try {
          transporter.close();
        } catch (_) {
          // ignore close error
        }
      }
    }
  };
}

module.exports = {
  handler: createHandler(),
  createHandler,
  validatePayload,
  buildVerificationEmail,
  secretsMatch,
};
