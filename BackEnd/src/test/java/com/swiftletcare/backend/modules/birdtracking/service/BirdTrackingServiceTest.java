package com.swiftletcare.backend.modules.birdtracking.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.swiftletcare.backend.modules.birdtracking.entity.BirdTrackingLog;
import com.swiftletcare.backend.modules.birdtracking.repository.BirdTrackingCameraStateRepository;
import com.swiftletcare.backend.modules.birdtracking.repository.BirdTrackingRepository;
import com.swiftletcare.backend.modules.notification.service.WebSocketBroadcaster;
import com.swiftletcare.backend.modules.notification.service.TelegramNotificationService;
import com.swiftletcare.backend.modules.notification.service.DiscordNotificationService;
import com.swiftletcare.backend.modules.storage.service.MinioStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskExecutor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BirdTrackingServiceTest {
    private static final String EVENT_ID = UUID.randomUUID().toString();
    private BirdTrackingRepository repository;
    private TelegramNotificationService telegram;
    private DiscordNotificationService discord;
    private MinioStorageService storage;
    private BirdTrackingService service;
    private BirdTrackingLog event;
    private final List<Runnable> queuedTasks = new ArrayList<>();

    @BeforeEach
    void setUp() {
        repository = mock(BirdTrackingRepository.class);
        var stateRepository = mock(BirdTrackingCameraStateRepository.class);
        var broadcaster = mock(WebSocketBroadcaster.class);
        telegram = mock(TelegramNotificationService.class);
        discord = mock(DiscordNotificationService.class);
        storage = mock(MinioStorageService.class);
        TaskExecutor executor = queuedTasks::add;
        service = new BirdTrackingService(repository, new ObjectMapper(), stateRepository,
                broadcaster, telegram, discord, storage, executor);
        event = BirdTrackingLog.builder().eventId(EVENT_ID).cameraId("cam-01")
                .eventType("THREAT_ALERT").description("Owl detected").build();
        when(repository.findByEventId(EVENT_ID)).thenReturn(Optional.of(event));
        when(repository.save(any(BirdTrackingLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(storage.getPresignedImageUrl("alerts/2026-11-11/cam-01/" + EVENT_ID + ".jpg"))
                .thenReturn("https://images.example/alert.jpg");
        when(telegram.channelName()).thenReturn("Telegram");
        when(discord.channelName()).thenReturn("Discord");
        // Discord is healthy by default; individual tests override it to simulate failures.
        when(discord.sendText("Owl detected")).thenReturn(true);
        when(discord.sendImage("https://images.example/alert.jpg")).thenReturn(true);
    }

    @Test
    void imageDeliveryQueuesTelegramWithoutBlockingMqttAndDoesNotNotifySuccessfulDuplicate() {
        String payload = """
                {"eventId":"%s","snapshotKey":"alerts/2026-11-11/cam-01/%s.jpg"}
                """.formatted(EVENT_ID, EVENT_ID);
        service.process("swiftletcare/house-01/cam-01/alert-image", payload);

        assertEquals(1, queuedTasks.size());
        verifyNoInteractions(telegram);

        when(telegram.sendText("Owl detected")).thenReturn(true);
        when(telegram.sendImage("https://images.example/alert.jpg")).thenReturn(true);
        queuedTasks.remove(0).run();
        assertTrue(event.isTelegramTextNotified());
        assertTrue(event.isTelegramNotified());
        assertEquals(1, event.getTelegramAttempts());
        assertEquals("text and image accepted by Telegram", event.getTelegramLastResult());

        service.process("swiftletcare/house-01/cam-01/alert-image", payload);
        assertTrue(queuedTasks.isEmpty());
        verify(telegram, times(1)).sendText("Owl detected");
        verify(telegram, times(1)).sendImage("https://images.example/alert.jpg");
    }

    @Test
    void imageRetryDoesNotRepeatTextThatTelegramAlreadyAccepted() {
        String payload = """
                {"eventId":"%s","snapshotKey":"alerts/2026-11-11/cam-01/%s.jpg"}
                """.formatted(EVENT_ID, EVENT_ID);
        when(telegram.sendText("Owl detected")).thenReturn(true);
        when(telegram.sendImage("https://images.example/alert.jpg")).thenReturn(false, true);

        service.process("swiftletcare/house-01/cam-01/alert-image", payload);
        queuedTasks.remove(0).run();
        assertTrue(event.isTelegramTextNotified());
        assertEquals(1, event.getTelegramAttempts());
        assertEquals("text accepted; Telegram rejected image", event.getTelegramLastResult());

        service.process("swiftletcare/house-01/cam-01/alert-image", payload);
        queuedTasks.remove(0).run();
        assertTrue(event.isTelegramNotified());
        assertEquals(2, event.getTelegramAttempts());
        verify(telegram, times(1)).sendText("Owl detected");
        verify(telegram, times(2)).sendImage("https://images.example/alert.jpg");
    }

    @Test
    void sendsAlertTextImmediatelyAndSendsImageLaterWithoutRepeatingText() {
        when(repository.findByEventId(EVENT_ID)).thenReturn(Optional.empty(), Optional.of(event));        when(telegram.sendText("Owl detected")).thenReturn(true);
        when(telegram.sendImage("https://images.example/alert.jpg")).thenReturn(true);

        String alertPayload = """
                {"eventId":"%s","class":"owl","confidence":0.9,"snapshotKey":null}
                """.formatted(EVENT_ID);
        service.process("swiftletcare/house-01/cam-01/alert", alertPayload);

        assertEquals(1, queuedTasks.size());
        queuedTasks.remove(0).run();
        assertTrue(event.isTelegramTextNotified());
        assertEquals(1, event.getTelegramAttempts());
        assertEquals("alert text accepted; waiting for image", event.getTelegramLastResult());
        verify(telegram, times(1)).sendText("Owl detected");
        verify(telegram, never()).sendImage(any());

        String imagePayload = """
                {"eventId":"%s","snapshotKey":"alerts/2026-11-11/cam-01/%s.jpg"}
                """.formatted(EVENT_ID, EVENT_ID);
        service.process("swiftletcare/house-01/cam-01/alert-image", imagePayload);
        assertEquals(1, queuedTasks.size());
        queuedTasks.remove(0).run();

        assertTrue(event.isTelegramTextNotified());
        assertTrue(event.isTelegramNotified());
        assertEquals(2, event.getTelegramAttempts());
        verify(telegram, times(1)).sendText("Owl detected");
        verify(telegram, times(1)).sendImage("https://images.example/alert.jpg");
    }

    @Test
    void threatAlertsAreAlsoDeliveredToDiscord() {
        when(repository.findByEventId(EVENT_ID)).thenReturn(Optional.empty(), Optional.of(event));
        when(telegram.sendText("Owl detected")).thenReturn(true);
        when(telegram.sendImage("https://images.example/alert.jpg")).thenReturn(true);
        when(discord.sendText("Owl detected")).thenReturn(true);
        when(discord.sendImage("https://images.example/alert.jpg")).thenReturn(true);

        service.process("swiftletcare/house-01/cam-01/alert", """
                {"eventId":"%s","class":"owl","confidence":0.9,"snapshotKey":null}
                """.formatted(EVENT_ID));
        queuedTasks.remove(0).run();

        when(repository.findByEventId(EVENT_ID)).thenReturn(Optional.of(event));
        service.process("swiftletcare/house-01/cam-01/alert-image", """
                {"eventId":"%s","snapshotKey":"alerts/2026-11-11/cam-01/%s.jpg"}
                """.formatted(EVENT_ID, EVENT_ID));
        queuedTasks.remove(0).run();

        assertTrue(event.isDiscordTextNotified());
        assertTrue(event.isDiscordNotified());
        assertEquals("text and image accepted by Discord", event.getDiscordLastResult());
        verify(discord, times(1)).sendText("Owl detected");
        verify(discord, times(1)).sendImage("https://images.example/alert.jpg");
    }

    @Test
    void discordFailureDoesNotBlockTelegramAndRetriesIndependently() {
        when(telegram.sendText("Owl detected")).thenReturn(true);
        when(telegram.sendImage("https://images.example/alert.jpg")).thenReturn(true);
        // Discord rejects the first attempt, then accepts a retry.
        when(discord.sendText("Owl detected")).thenReturn(false, true);
        when(discord.sendImage("https://images.example/alert.jpg")).thenReturn(true);

        String imagePayload = """
                {"eventId":"%s","snapshotKey":"alerts/2026-11-11/cam-01/%s.jpg"}
                """.formatted(EVENT_ID, EVENT_ID);
        service.process("swiftletcare/house-01/cam-01/alert-image", imagePayload);
        assertEquals(1, queuedTasks.size());
        queuedTasks.remove(0).run();

        // Telegram succeeded even though Discord rejected the text.
        assertTrue(event.isTelegramNotified());
        assertTrue(event.isTelegramTextNotified());
        assertFalse(event.isDiscordTextNotified());
        assertFalse(event.isDiscordNotified());
        assertEquals(1, event.getDiscordAttempts());

        service.process("swiftletcare/house-01/cam-01/alert-image", imagePayload);
        assertEquals(1, queuedTasks.size());
        queuedTasks.remove(0).run();

        // The retry must not resend Telegram, which already succeeded.
        assertTrue(event.isDiscordNotified());
        assertEquals(2, event.getDiscordAttempts());
        verify(telegram, times(1)).sendText("Owl detected");
        verify(telegram, times(1)).sendImage("https://images.example/alert.jpg");
        verify(discord, times(2)).sendText("Owl detected");
    }
}
