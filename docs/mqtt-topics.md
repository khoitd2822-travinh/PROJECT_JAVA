# Edge AI MQTT contract

Base topic: `swiftletcare/{houseId}/{cameraId}`. The edge AI implementation is the
source of truth for this contract.

| Topic suffix | Required fields | Meaning |
| --- | --- | --- |
| `count` | `eventId`, `event` (`IN`/`OUT`), `trackId`, `in`, `out`, `current`, `ts` | A single line-crossing event. |
| `alert` | `eventId`, `type`, `class`, `confidence`, `snapshotKey` (nullable), `ts` | A new predator alert. |
| `alert-image` | `eventId`, `snapshotKey`, `ts` | Adds an S3 image to an existing alert. |
| `heartbeat` | `fps`, `in`, `out`, `current`, `ts` | Liveness/state only; no event id. |
| `status` | `online` | Retained liveness state; no event id. |

`eventId` is a UUID generated once for every new count/alert. MQTT retries must send
the same ID. Backend has a unique database constraint and never increments or notifies
again when the same count/alert is delivered twice. `alert-image` updates that existing
event and never creates a new alert; backend temporarily retains an image that arrives
before its alert. S3 object keys use
`alerts/YYYY-MM-DD/{cameraId}/{eventId}.jpg`, where the date is Asia/Ho_Chi_Minh.

Set these environment variables on the AI edge to enable upload: `S3_ENDPOINT`,
`S3_ACCESS_KEY`, `S3_SECRET_KEY`, `S3_BUCKET`, and optional `S3_SECURE=true`.
Without them, AI deliberately sends the alert with `snapshotKey: null` and retains the
local image.

## Alert delivery (Telegram and Discord)

The backend sends the alert text as soon as it receives the `alert`, on every enabled
channel. If the image is unavailable at that point, the text is still sent; when an
`alert-image` arrives, the backend stores its key, creates a short-lived presigned URL,
and sends the image separately. Each channel keeps its own delivery state (text/image
accepted, attempts, and result) on the alert, so Telegram and Discord retry
independently. A failed request is logged and can be retried by a redelivery, up to
three attempts per channel; successfully sent text is not repeated when retrying a
failed image, and a successfully sent image is never sent again. A failure on one
channel never blocks the other.

Configure the backend with `TELEGRAM_BOT_TOKEN`, `TELEGRAM_WEBHOOK_URL`,
`TELEGRAM_WEBHOOK_SECRET`, and optionally `DISCORD_BOT_TOKEN` in `BackEnd/.env` (copy
the format from `BackEnd/.env.example`). Spring Boot loads this file automatically when
started from the `BackEnd` directory. Keep `.env` local and never commit or share it.
Users link their Telegram chat through the web-generated code; no chat ID is entered
manually. Create the bot with Telegram's BotFather and start a private conversation
with it.

For Discord, create a bot in the Discord Developer Portal, invite it to your server,
and generate a link code under "Thông báo" in the web app. Then run `/link <code>` in
that server; alerts are sent to the linked user as a direct message. The bot needs the
`GUILD_MESSAGES` and `DIRECT_MESSAGES` gateway intents (neither is privileged).

Set `S3_PUBLIC_ENDPOINT` to the HTTPS
S3-compatible endpoint that Telegram and Discord can reach; keep
`S3_ENDPOINT` as the endpoint used internally by the backend and edge. Do not use
`localhost` or a LAN-only address for the public endpoint. The authenticated test
endpoint is
`POST /api/v1/notification/test-alert?message=...&imageUrl=...&channel=all`; `channel`
accepts `telegram`, `discord`, or `all` (default). It reports per-channel success and
returns HTTP 200 only when at least one channel accepted both messages. The `imageUrl`
must be a public HTTPS URL.

FE subscribes to `/topic/bird-tracking/{houseId}/{cameraId}` for count, alert,
alert-image, heartbeat and status. It can bootstrap state with
`GET /api/v1/bird-tracking/cameras/{cameraId}/state` and fetch history/current through
the existing bird-tracking APIs.

---

# Telemetry & Actuation MQTT contract (`ESP32_ZONE_1`)

Base namespace for environmental sensing & relay control (zone `1`, board `ESP32_ZONE_1`):

| Topic | Direction | Purpose |
| --- | --- | --- |
| `swiftlet/telemetry/1/1` | ESP32 -> BE | Periodic sensor & relay payload (`boardId`, `bootId`, `farmId`, `zoneId`, `temp`, `hum`, `co2`, `light`, `gasRaw`, `relays`, `modes`, `valid`, `clockReady`). |
| `swiftlet/heartbeat/1/1` | ESP32 -> BE | Liveness & runtime state (`boardId`, `bootId`, `seq`, `uptime`, `wifiRssi`, `clockReady`, `relays`, `modes`). |
| `swiftlet/status/1/1` | ESP32 -> BE | Retained online/offline LWT status (`online`, `boardId`, `bootId`). |
| `swiftlet/command/1/1` | BE -> ESP32 | Actuation command (`commandId`, `boardId`, `target`, `mode`, `action`, `state`, `expiresAt`). Targets: `fan`, `fan_smoke`, `mist`, `heat`, `alarm`. |
| `swiftlet/ack/1/1` | ESP32 -> BE | Non-retained command acknowledgement (`commandId`, `boardId`, `target`, `status`, `appliedMode`, `appliedState`). |

## Automatic per-machine Wi-Fi & LAN IP config

Never commit personal Wi-Fi passwords or LAN IPs to Git. Both `firmware/esp32-main` and
`firmware/esp32-cam` automatically run `firmware/scripts/pio_auto_local_config.py` before
every `pio run` build (or run `python firmware/scripts/setup_local_config.py --yes` directly)
to detect the machine's active LAN IP and Wi-Fi SSID/password and generate git-ignored local
headers (`config.local.h` and `wifi_config.local.h`).

