"use strict";

const crypto = require("crypto");
const tls = require("tls");

const SMTP_HOST = "smtp.gmail.com";
const SMTP_PORT = 465;
const SOCKET_TIMEOUT_MS = 8000;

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
  const direct = getHeader(headers, "x-smtp-test-secret");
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

/**
 * Tests DNS + TCP + TLS handshake + SMTP 220 greeting + EHLO + QUIT on smtp.gmail.com:465.
 * Does NOT authenticate, request credentials, or send any email.
 */
function probeGmailSmtpTls(options) {
  const host = (options && options.host) || SMTP_HOST;
  const port = (options && options.port) || SMTP_PORT;
  const timeoutMs = (options && options.timeoutMs) || SOCKET_TIMEOUT_MS;
  const tlsConnect = (options && options.tlsConnect) || tls.connect;

  return new Promise((resolve) => {
    const startedAt = Date.now();
    let settled = false;
    let stage = "connect";
    let buffer = "";
    let step = "await_greeting";
    let tlsInfo = {
      tlsConnected: false,
      tlsAuthorized: false,
      tlsProtocol: null,
      tlsCipher: null,
    };
    let smtpBannerCode = null;
    let smtpBannerHost = null;
    let ehloOk = false;

    const finish = (result) => {
      if (settled) {
        return;
      }
      settled = true;
      try {
        socket.destroy();
      } catch (_) {
        // ignore cleanup error
      }
      resolve({
        ...result,
        host,
        port,
        latencyMs: Date.now() - startedAt,
        emailSent: false,
        authAttempted: false,
      });
    };

    const socket = tlsConnect(
      {
        host,
        port,
        servername: host,
        rejectUnauthorized: true,
        minVersion: "TLSv1.2",
      },
      () => {
        stage = "await_greeting";
        const cipher = typeof socket.getCipher === "function" ? socket.getCipher() : null;
        tlsInfo = {
          tlsConnected: true,
          tlsAuthorized: Boolean(socket.authorized),
          tlsProtocol: typeof socket.getProtocol === "function" ? socket.getProtocol() : null,
          tlsCipher: cipher ? cipher.name : null,
        };
      }
    );

    socket.setEncoding("utf8");
    socket.setTimeout(timeoutMs);

    socket.on("data", (chunk) => {
      buffer += chunk;
      const lines = buffer.split(/\r?\n/);
      buffer = lines.pop() || "";

      for (const line of lines) {
        if (!line) {
          continue;
        }
        // Final line of an SMTP multi-line reply has a space after the 3-digit code (e.g., "250 OK").
        const match = /^(\d{3})([ -])(.*)$/.exec(line);
        if (!match || match[2] === "-") {
          continue;
        }

        const code = Number(match[1]);
        const text = match[3];

        if (step === "await_greeting") {
          smtpBannerCode = code;
          smtpBannerHost = text.split(/\s+/)[0] || null;
          if (code === 220) {
            step = "await_ehlo";
            stage = "ehlo";
            socket.write("EHLO netlify-smtp-test.local\r\n");
          } else {
            finish({
              ok: false,
              stage: "greeting",
              errorCode: `SMTP_${code}`,
              error: `Unexpected SMTP greeting code: ${code}`,
              ...tlsInfo,
              smtpBannerCode,
              smtpBannerHost,
              ehloOk,
            });
            return;
          }
        } else if (step === "await_ehlo") {
          ehloOk = code >= 200 && code < 300;
          step = "closing";
          stage = "quit";
          socket.write("QUIT\r\n");
          finish({
            ok: ehloOk,
            stage: ehloOk ? "complete" : "ehlo",
            ...(ehloOk ? {} : { errorCode: `SMTP_${code}`, error: `Unexpected EHLO code: ${code}` }),
            ...tlsInfo,
            smtpBannerCode,
            smtpBannerHost,
            ehloOk,
          });
          return;
        }
      }
    });

    socket.on("timeout", () => {
      finish({
        ok: false,
        stage,
        errorCode: "ETIMEDOUT",
        error: `Connection timed out after ${timeoutMs}ms`,
        ...tlsInfo,
        smtpBannerCode,
        smtpBannerHost,
        ehloOk,
      });
    });

    socket.on("error", (err) => {
      finish({
        ok: false,
        stage,
        errorCode: (err && err.code) || "TLS_ERROR",
        error: (err && err.code) ? `Network/TLS error: ${err.code}` : "Network/TLS connection failed",
        ...tlsInfo,
        smtpBannerCode,
        smtpBannerHost,
        ehloOk,
      });
    });

    socket.on("end", () => {
      if (!settled) {
        finish({
          ok: smtpBannerCode === 220 && ehloOk,
          stage,
          errorCode: "CONNECTION_CLOSED",
          error: "Remote SMTP server closed the connection before test completed",
          ...tlsInfo,
          smtpBannerCode,
          smtpBannerHost,
          ehloOk,
        });
      }
    });
  });
}

async function handler(event) {
  if (!event || event.httpMethod !== "POST") {
    return jsonResponse(
      405,
      { ok: false, error: "Method not allowed. Use POST." },
      { Allow: "POST" }
    );
  }

  const configuredSecret = (process.env.SMTP_TEST_SECRET || "").trim();
  if (!configuredSecret) {
    return jsonResponse(500, {
      ok: false,
      error: "Server secret SMTP_TEST_SECRET is not configured.",
    });
  }

  const providedSecret = extractProvidedSecret(event.headers);
  if (!secretsMatch(configuredSecret, providedSecret)) {
    return jsonResponse(401, {
      ok: false,
      error: "Unauthorized.",
    });
  }

  const result = await probeGmailSmtpTls();
  return jsonResponse(result.ok ? 200 : 502, result);
}

module.exports = {
  handler,
  probeGmailSmtpTls,
  secretsMatch,
};
