# Discord notifications

## Configure the bot

1. Set `DISCORD_BOT_TOKEN` in `BackEnd/.env` (copy the key from `.env.example`).
   Keep the real token private; never commit it.
2. Invite the SwiftletCare bot to a server where users can run slash commands.
   The bot registers `/link` and `/unlink` when it joins a server.
3. Configure `S3_PUBLIC_ENDPOINT` to a public HTTPS endpoint so Discord can fetch
   alert images.

## Link an account

1. Sign in to SwiftletCare and open **Discord** in the dashboard.
2. Create a one-time link code.
3. In a server with the bot, run `/link` and enter the code.
4. Return to the dashboard and check the link status.

Codes expire after 10 minutes and can only be used once. Use `/unlink` in Discord
or the dashboard to disconnect an account.
