# Netlify Gmail SMTP Functions for ResolveIT

Standalone Node.js Netlify Functions deployed separately from `springapp/` and `reactapp/`:

1. **`/.netlify/functions/smtp-tls-test`** — Credentials-free TLS connectivity probe for `smtp.gmail.com:465`.
2. **`/.netlify/functions/send-verification-email`** — Secret-protected Gmail SMTP relay (port `465`, TLS) using Nodemailer. Accepts **only** the fixed ResolveIT verification email template and a validated single recipient address.

## Security Guarantees
- Requires `POST` and validates `EMAIL_RELAY_SECRET` (`x-email-relay-secret` or `Authorization: Bearer <secret>`) via constant-time SHA-256 comparison.
- Fails closed (`500`) if any required environment variable is missing.
- Rejects arbitrary relay fields (`from`, `cc`, `bcc`, `replyTo`, `subject`, `text`, `html`, custom URLs, etc.) with `400`.
- Validates recipient email format (single address only, rejects header injection characters) and token format (`^[A-Za-z0-9_-]{32,128}$`).
- Never logs or returns `GMAIL_USERNAME`, `GMAIL_APP_PASSWORD`, `EMAIL_RELAY_SECRET`, or verification tokens.

## Netlify Environment Variables

### For `send-verification-email`
| Variable | Required | Description |
| --- | --- | --- |
| `GMAIL_USERNAME` | Yes | Gmail address used as SMTP user and sender |
| `GMAIL_APP_PASSWORD` | Yes | Gmail 16-character App Password *(mark as secret)* |
| `EMAIL_RELAY_SECRET` | Yes | Strong random shared secret matching Render's `EMAIL_RELAY_SECRET` *(mark as secret)* |
| `FRONTEND_URL` | No | Defaults to `https://resolveit-frontend-swart.vercel.app` |

### For `smtp-tls-test`
| Variable | Required | Description |
| --- | --- | --- |
| `SMTP_TEST_SECRET` | Yes | Secret protecting the TLS connectivity probe |

## Local Unit Test
```powershell
cd netlify-smtp-test
npm install
npm test
```
The test uses a mocked Nodemailer transporter and does **not** send real emails or use real credentials.
