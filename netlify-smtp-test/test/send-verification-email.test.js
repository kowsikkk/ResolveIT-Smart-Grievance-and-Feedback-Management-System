"use strict";

const assert = require("assert");
const { createHandler, validatePayload, buildVerificationEmail, secretsMatch } = require("../netlify/functions/send-verification-email");

const VALID_TOKEN = "abcdefghijklmnopqrstuvwxyz0123456789-_ABCD";

(async () => {
  const sentMessages = [];
  const fakeOkHandler = createHandler({
    createTransporter: () => ({
      sendMail: async (msg) => {
        sentMessages.push(msg);
        return { messageId: "<mock-id@resolveit.local>" };
      },
      close: () => {},
    }),
  });

  // 1. Rejects non-POST
  const r405 = await fakeOkHandler({ httpMethod: "GET", headers: {} });
  assert.strictEqual(r405.statusCode, 405);

  // 2. Fails closed when env vars are missing
  delete process.env.EMAIL_RELAY_SECRET;
  delete process.env.GMAIL_USERNAME;
  delete process.env.GMAIL_APP_PASSWORD;
  const r500 = await fakeOkHandler({ httpMethod: "POST", headers: {}, body: "{}" });
  assert.strictEqual(r500.statusCode, 500);

  // Configure fictional test env values only
  process.env.EMAIL_RELAY_SECRET = "dummy-relay-secret-value";
  process.env.GMAIL_USERNAME = "sender.test@example.com";
  process.env.GMAIL_APP_PASSWORD = "dummy-app-password-value";
  process.env.FRONTEND_URL = "https://resolveit-frontend-swart.vercel.app";

  // 3. Rejects missing/wrong secret
  assert.strictEqual((await fakeOkHandler({ httpMethod: "POST", headers: {}, body: "{}" })).statusCode, 401);
  assert.strictEqual(
    (await fakeOkHandler({ httpMethod: "POST", headers: { "x-email-relay-secret": "wrong" }, body: "{}" })).statusCode,
    401
  );
  assert.strictEqual(secretsMatch("same", "same"), true);
  assert.strictEqual(secretsMatch("same", "diff"), false);

  // 4. Rejects open-relay fields, invalid recipients, and invalid tokens
  assert.ok(validatePayload(JSON.stringify({ to: "a@example.com", verificationToken: VALID_TOKEN, subject: "Spam" })).error);
  assert.ok(validatePayload(JSON.stringify({ to: "a@example.com", verificationToken: VALID_TOKEN, html: "<b>Hi</b>" })).error);
  assert.ok(validatePayload(JSON.stringify({ to: "a@example.com", verificationToken: VALID_TOKEN, cc: "b@example.com" })).error);
  assert.ok(validatePayload(JSON.stringify({ to: "a@example.com,b@example.com", verificationToken: VALID_TOKEN })).error);
  assert.ok(validatePayload(JSON.stringify({ to: "a@example.com\r\nBcc: b@example.com", verificationToken: VALID_TOKEN })).error);
  assert.ok(validatePayload(JSON.stringify({ to: "a@example.com", verificationToken: "short" })).error);
  assert.ok(validatePayload(JSON.stringify({ to: "a@example.com", verificationToken: VALID_TOKEN, type: "custom" })).error);

  const r400 = await fakeOkHandler({
    httpMethod: "POST",
    headers: { "x-email-relay-secret": process.env.EMAIL_RELAY_SECRET },
    body: JSON.stringify({ to: "user@example.com", verificationToken: VALID_TOKEN, subject: "Injected" }),
  });
  assert.strictEqual(r400.statusCode, 400);
  assert.strictEqual(sentMessages.length, 0);

  // 5. Sends fixed ResolveIT verification template using server-side sender
  const r200 = await fakeOkHandler({
    httpMethod: "POST",
    headers: { "x-email-relay-secret": process.env.EMAIL_RELAY_SECRET },
    body: JSON.stringify({
      to: "  User+Tag@Example.COM ",
      verificationToken: VALID_TOKEN,
      expiryMinutes: 15,
      type: "verification",
    }),
  });
  assert.strictEqual(r200.statusCode, 200);
  const body200 = JSON.parse(r200.body);
  assert.strictEqual(body200.ok, true);
  assert.strictEqual(body200.accepted, true);
  assert.ok(!r200.body.includes(VALID_TOKEN));
  assert.ok(!r200.body.includes("dummy-app-password-value"));
  assert.ok(!r200.body.includes("dummy-relay-secret-value"));

  assert.strictEqual(sentMessages.length, 1);
  assert.strictEqual(sentMessages[0].to, "user+tag@example.com");
  assert.strictEqual(sentMessages[0].from.address, "sender.test@example.com");
  assert.strictEqual(sentMessages[0].subject, "Email Verification - ResolveIT");
  assert.ok(sentMessages[0].text.includes("https://resolveit-frontend-swart.vercel.app/verify-email?token="));
  assert.ok(sentMessages[0].text.includes("expire in 15 minutes"));

  // 6. Accepts Authorization: Bearer secret header as well
  const rBearer = await fakeOkHandler({
    httpMethod: "POST",
    headers: { Authorization: `Bearer ${process.env.EMAIL_RELAY_SECRET}` },
    body: JSON.stringify({ to: "user2@example.com", verificationToken: VALID_TOKEN }),
  });
  assert.strictEqual(rBearer.statusCode, 200);
  assert.strictEqual(sentMessages.length, 2);

  // 7. Returns sanitized 502 on SMTP failure without leaking credentials or token
  const fakeFailHandler = createHandler({
    createTransporter: () => ({
      sendMail: async () => {
        const err = new Error("Auth failed for dummy-app-password-value and " + VALID_TOKEN);
        err.code = "EAUTH";
        err.responseCode = 535;
        throw err;
      },
      close: () => {},
    }),
  });
  const r502 = await fakeFailHandler({
    httpMethod: "POST",
    headers: { "x-email-relay-secret": process.env.EMAIL_RELAY_SECRET },
    body: JSON.stringify({ to: "user@example.com", verificationToken: VALID_TOKEN }),
  });
  assert.strictEqual(r502.statusCode, 502);
  assert.ok(!r502.body.includes("dummy-app-password-value"));
  assert.ok(!r502.body.includes(VALID_TOKEN));
  assert.strictEqual(JSON.parse(r502.body).errorCode, "EAUTH");

  // 8. Template builder encodes special chars safely
  const built = buildVerificationEmail("a+b@example.com", VALID_TOKEN, 10, "https://resolveit-frontend-swart.vercel.app/");
  assert.ok(built.text.includes("email=a%2Bb%40example.com"));
  assert.ok(built.text.includes("expire in 10 minutes"));

  console.log("ALL_SEND_VERIFICATION_EMAIL_CHECKS_PASSED");
})().catch((e) => {
  console.error(e);
  process.exit(1);
});
