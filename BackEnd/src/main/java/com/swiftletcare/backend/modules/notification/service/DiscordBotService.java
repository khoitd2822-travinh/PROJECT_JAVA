package com.swiftletcare.backend.modules.notification.service;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.entities.Activity;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.events.guild.GuildJoinEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.events.session.ReadyEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.requests.GatewayIntent;
import javax.annotation.Nonnull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Service;

import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class DiscordBotService extends ListenerAdapter {
    private static final Logger log = LoggerFactory.getLogger(DiscordBotService.class);
    private final String botToken;
    private final DiscordLinkService linkService;
    private final Environment environment;
    private final AtomicBoolean ready = new AtomicBoolean();
    private volatile JDA jda;

    public DiscordBotService(@Value("${discord.bot.token:}") String botToken,
                             DiscordLinkService linkService,
                             Environment environment) {
        this.botToken = botToken;
        this.linkService = linkService;
        this.environment = environment;
    }

    @PostConstruct
    public void start() {
        if (environment.acceptsProfiles(Profiles.of("test"))) {
            log.info("Discord bot is disabled for the test profile");
            return;
        }
        if (botToken == null || botToken.isBlank()) {
            log.warn("Discord bot token is not configured; Discord notifications are disabled");
            return;
        }
        try {
            jda = JDABuilder.createDefault(botToken,
                            GatewayIntent.GUILD_MESSAGES,
                            GatewayIntent.DIRECT_MESSAGES)
                    .setActivity(Activity.playing("SwiftletCare alerts"))
                    .addEventListeners(this)
                    .build();
        } catch (RuntimeException exception) {
            // A bad token or a Discord outage must not stop the backend from serving
            // telemetry and device control; only Discord delivery is disabled.
            jda = null;
            log.error("Could not start the Discord bot; Discord alerts are disabled ({})",
                    exception.getClass().getSimpleName(), exception);
        }
    }

    @Override
    public void onReady(@Nonnull ReadyEvent event) {
        ready.set(true);
        event.getJDA().getGuilds().forEach(this::registerGuildCommands);
    }

    @Override
    public void onGuildJoin(@Nonnull GuildJoinEvent event) {
        registerGuildCommands(event.getGuild());
    }

    private void registerGuildCommands(Guild guild) {
        guild.updateCommands().addCommands(
                Commands.slash("link", "Link your SwiftletCare account")
                        .addOption(OptionType.STRING, "code", "One-time code from SwiftletCare", true),
                Commands.slash("unlink", "Stop receiving SwiftletCare Discord alerts")
        ).queue(
                ignored -> log.info("Discord slash commands registered for server {}", guild.getName()),
                failure -> log.error("Could not register Discord slash commands for server {}",
                        guild.getName(), failure)
        );
    }

    @Override
    public void onSlashCommandInteraction(@Nonnull SlashCommandInteractionEvent event) {
        String discordUserId = event.getUser().getId();
        switch (event.getName()) {
            case "link" -> link(event, discordUserId);
            case "unlink" -> unlink(event, discordUserId);
            default -> log.debug("Ignoring unsupported Discord slash command {}", event.getName());
        }
    }

    @Override
    public void onMessageReceived(@Nonnull MessageReceivedEvent event) {
        if (event.getAuthor().isBot()) return;

        boolean directMessage = event.isFromType(ChannelType.PRIVATE);
        boolean mentionsBot = event.getMessage().getMentions().getUsers().stream()
                .anyMatch(user -> user.getId().equals(event.getJDA().getSelfUser().getId()));
        if (!directMessage && !mentionsBot) return;

        event.getChannel().sendMessage(
                "Để liên kết SwiftletCare: vào web tạo mã liên kết, sau đó dùng lệnh `/link` "
                        + "trong server và nhập mã vào trường `code`. Không gửi mã liên kết "
                        + "thành tin nhắn thường. Xác nhận liên kết chỉ hiển thị với bạn.")
                .queue(
                        ignored -> {},
                        failure -> log.warn("Could not send Discord link instructions ({})",
                                failure.getClass().getSimpleName())
                );
    }

    private void link(SlashCommandInteractionEvent event, String discordUserId) {
        var codeOption = event.getOption("code");
        if (codeOption == null) {
            reply(event, "Thiếu mã liên kết. Hãy tạo mã mới trong SwiftletCare rồi thử lại.");
            return;
        }
        String code = codeOption.getAsString();
        try {
            String reply = linkService.linkUser(code, discordUserId)
                    ? "Đã liên kết SwiftletCare. Cảnh báo sẽ được gửi riêng cho bạn qua Discord DM."
                    : "Mã không hợp lệ hoặc đã hết hạn. Hãy tạo mã mới trong SwiftletCare.";
            reply(event, reply);
        } catch (DiscordUserAlreadyLinkedException exception) {
            reply(event, "Tài khoản Discord này đã được liên kết với một tài khoản SwiftletCare khác.");
        }
    }

    private void unlink(SlashCommandInteractionEvent event, String discordUserId) {
        boolean unlinked = linkService.unlinkDiscordUser(discordUserId);
        reply(event, unlinked
                ? "Đã ngắt liên kết. Bạn sẽ không nhận cảnh báo SwiftletCare qua Discord nữa."
                : "Tài khoản Discord này chưa được liên kết với SwiftletCare.");
    }

    private void reply(SlashCommandInteractionEvent event, @Nonnull String message) {
        event.reply(message).setEphemeral(true).queue(
                ignored -> {},
                failure -> log.warn("Could not reply to Discord slash command ({})",
                        failure.getClass().getSimpleName())
        );
    }

    public JDA getReadyJda() {
        return ready.get() ? jda : null;
    }

    @PreDestroy
    public void stop() {
        ready.set(false);
        JDA current = jda;
        if (current != null) current.shutdown();
    }
}
