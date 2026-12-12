package com.swiftletcare.backend.modules.notification.service;

import com.swiftletcare.backend.modules.auth.repository.UserRepository;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.concrete.PrivateChannel;
import net.dv8tion.jda.api.requests.restaction.CacheRestAction;
import net.dv8tion.jda.api.requests.restaction.MessageCreateAction;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class DiscordNotificationServiceTest {
    private final DiscordBotService botService = mock(DiscordBotService.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final DiscordNotificationService service =
            new DiscordNotificationService(botService, userRepository);

    @Test
    void doesNotSendWhenBotIsNotReadyOrNoDiscordUsersAreLinked() {
        when(botService.getReadyJda()).thenReturn(null);
        assertFalse(service.sendText("Alert"));

        when(botService.getReadyJda()).thenReturn(mock(JDA.class));
        when(userRepository.findAllDiscordUserIds()).thenReturn(List.of());
        assertFalse(service.sendText("Alert"));
    }

    @Test
    void rejectsEmptyMessagesAndNonPublicImageUrls() {
        assertFalse(service.sendText(" "));
        assertFalse(service.sendImage("https://localhost/image.jpg"));
        assertFalse(service.sendImage("https://192.168.1.10/image.jpg"));
        verifyNoInteractions(botService, userRepository);
    }

    @Test
    void sendsAlertTextAndSnapshotInOneDiscordMessage() {
        JDA jda = mock(JDA.class);
        User user = mock(User.class);
        @SuppressWarnings("unchecked")
        CacheRestAction<User> retrieveUser = mock(CacheRestAction.class);
        @SuppressWarnings("unchecked")
        CacheRestAction<PrivateChannel> openChannel = mock(CacheRestAction.class);
        AtomicReference<String> sentText = new AtomicReference<>();
        AtomicReference<MessageEmbed> sentEmbed = new AtomicReference<>();
        MessageCreateAction message = mock(MessageCreateAction.class, invocation -> {
            if ("setEmbeds".equals(invocation.getMethod().getName())) {
                Object argument = invocation.getArgument(0);
                if (argument instanceof MessageEmbed embed) sentEmbed.set(embed);
                else if (argument instanceof MessageEmbed[] embeds && embeds.length > 0) {
                    sentEmbed.set(embeds[0]);
                }
                return invocation.getMock();
            }
            return RETURNS_SELF.answer(invocation);
        });
        PrivateChannel channel = mock(PrivateChannel.class, invocation -> {
            if ("sendMessage".equals(invocation.getMethod().getName())) {
                sentText.set(invocation.getArgument(0));
                return message;
            }
            return RETURNS_SELF.answer(invocation);
        });

        when(botService.getReadyJda()).thenReturn(jda);
        when(userRepository.findAllDiscordUserIds()).thenReturn(List.of("discord-user"));
        when(jda.retrieveUserById("discord-user")).thenReturn(retrieveUser);
        when(retrieveUser.complete()).thenReturn(user);
        when(user.openPrivateChannel()).thenReturn(openChannel);
        when(openChannel.complete()).thenReturn(channel);
        when(channel.sendMessage("Owl detected")).thenReturn(message);

        assertTrue(service.sendAlertWithImage("Owl detected", "https://images.example/alert.jpg"));

        assertEquals("Owl detected", sentText.get());
        MessageEmbed embed = sentEmbed.get();
        assertNotNull(embed);
        var image = embed.getImage();
        assertNotNull(image);
        assertEquals("https://images.example/alert.jpg", image.getUrl());
        assertEquals(1, mockingDetails(channel).getInvocations().size());
    }
}
