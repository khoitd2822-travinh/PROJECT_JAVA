package com.swiftletcare.backend.modules.notification.service;

import com.swiftletcare.backend.modules.auth.repository.UserRepository;
import net.dv8tion.jda.api.JDA;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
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
}
