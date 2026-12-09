# Notification channels (Telegram and Discord)

Both channels are optional. Leave a channel's token empty and it stays disabled —
the backend still starts, serves telemetry and accepts device commands.

## Configure

Copy `BackEnd/.env.example` to `BackEnd/.env` and fill in what you need. `.env` is
git-ignored; never commit real credentials.

### Telegram

1. Create a bot with `@BotFather` and set `TELEGRAM_BOT_TOKEN`.
2. Start a private conversation with the bot.
3. `TELEGRAM_WEBHOOK_URL` and `TELEGRAM_WEBHOOK_SECRET` are only needed when the
   backend is reachable on a public HTTPS host. Locally, leave them empty.

### Discord

1. Create a bot in the Discord Developer Portal and set `DISCORD_BOT_TOKEN`.
2. Enable **Message Content Intent** so `/link` and `/unlink` work.
3. Invite the bot to a server; it registers `/link` and `/unlink` when it joins.

## Link an account

1. Sign in to SwiftletCare and open **Thông báo** in the dashboard.
2. Create a one-time link code.
3. Telegram: send the code to the bot. Discord: run `/link <code>` in the server.
4. Return to the dashboard and check the link status.

Codes expire after 10 minutes and can only be used once. Use `/unlink` in Discord,
or the dashboard, to disconnect.

## Alert images

Discord and Telegram both fetch images by URL, so the URL must be a public HTTPS
endpoint. Set `S3_PUBLIC_ENDPOINT` to an address those services can reach; keep
`S3_ENDPOINT` as the address the backend and edge use internally. When
`S3_PUBLIC_ENDPOINT` is empty, alert text is still delivered and the image is skipped
with a warning in the log.

## Test a channel

```bash
curl -X POST "http://localhost:8080/api/v1/notification/test-alert?message=test&imageUrl=https%3A%2F%2Fexample.com%2Fa.jpg&channel=all" \
  -H "Authorization: Bearer <token>"
```

`channel` accepts `telegram`, `discord` or `all` (default). The response reports
per-channel success and returns HTTP 200 only when at least one channel accepted
both the text and the image.
