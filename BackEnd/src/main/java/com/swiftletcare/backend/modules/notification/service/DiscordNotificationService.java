package com.swiftletcare.backend.modules.notification.service;

import com.swiftletcare.backend.modules.auth.repository.UserRepository;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.List;
import java.util.function.Function;

@Service
public class DiscordNotificationService {
    private static final Logger log = LoggerFactory.getLogger(DiscordNotificationService.class);

    private final DiscordBotService botService;
    private final UserRepository userRepository;

    public DiscordNotificationService(DiscordBotService botService, UserRepository userRepository) {
        this.botService = botService;
        this.userRepository = userRepository;
    }

    public boolean sendAlertWithImage(String text, String imageUrl) {
        if (text == null || text.isBlank()) {
            log.warn("Discord alert text was empty; message was not sent");
            return false;
        }
        if (!isPublicHttpsUrl(imageUrl)) {
            log.warn("Discord alert image URL is not a public HTTPS URL");
            return false;
        }
        return sendToLinkedUsers(user -> user.openPrivateChannel().complete()
                .sendMessage(text)
                .setEmbeds(new EmbedBuilder().setImage(imageUrl).build())
                .complete());
    }

    public boolean sendText(String text) {
        if (text == null || text.isBlank()) {
            log.warn("Discord alert text was empty; message was not sent");
            return false;
        }
        return sendToLinkedUsers(user -> user.openPrivateChannel().complete()
                .sendMessage(text).complete());
    }

    public boolean sendImage(String imageUrl) {
        if (!isPublicHttpsUrl(imageUrl)) {
            log.warn("Discord alert image URL is not a public HTTPS URL");
            return false;
        }
        return sendToLinkedUsers(user -> user.openPrivateChannel().complete()
                .sendMessageEmbeds(new EmbedBuilder().setImage(imageUrl).build()).complete());
    }

    private boolean sendToLinkedUsers(Function<User, ?> delivery) {
        JDA jda = botService.getReadyJda();
        if (jda == null) {
            log.warn("Discord bot is not ready; notification was not sent");
            return false;
        }

        List<String> userIds = userRepository.findAllDiscordUserIds();
        if (userIds.isEmpty()) {
            log.warn("No Discord users are linked; alert was not sent");
            return false;
        }

        int sent = 0;
        int failures = 0;
        for (String userId : userIds) {
            if (userId == null || userId.isBlank()) {
                failures++;
                continue;
            }
            try {
                User user = jda.retrieveUserById(userId).complete();
                if (user == null) {
                    failures++;
                    continue;
                }
                delivery.apply(user);
                sent++;
            } catch (RuntimeException exception) {
                failures++;
                log.warn("Discord delivery failed for user {} ({})",
                        userId, exception.getClass().getSimpleName());
            }
        }
        if (failures > 0) log.warn("Discord delivery failed for {} linked user(s)", failures);
        return sent > 0;
    }

    private boolean isPublicHttpsUrl(String value) {
        if (value == null || value.isBlank()) return false;
        try {
            URI uri = URI.create(value);
            String host = uri.getHost();
            return "https".equalsIgnoreCase(uri.getScheme()) && host != null && isPublicHost(host);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private boolean isPublicHost(String host) {
        String normalized = host.toLowerCase(java.util.Locale.ROOT);
        if (normalized.equals("localhost") || normalized.endsWith(".localhost")
                || normalized.endsWith(".local") || normalized.endsWith(".lan")
                || normalized.endsWith(".internal")) {
            return false;
        }
        String address = normalized.replace("[", "").replace("]", "");
        if (!address.matches("[0-9.]+") && !address.contains(":")) return true;
        try {
            var ip = java.net.InetAddress.getByName(address);
            return !ip.isAnyLocalAddress() && !ip.isLoopbackAddress()
                    && !ip.isLinkLocalAddress() && !ip.isSiteLocalAddress();
        } catch (java.net.UnknownHostException exception) {
            return false;
        }
    }
}
