package com.swiftletcare.backend.modules.birdtracking.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doReturn;
import org.springframework.core.task.TaskExecutor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.swiftletcare.backend.modules.birdtracking.entity.BirdTrackingLog;
import com.swiftletcare.backend.modules.birdtracking.repository.BirdTrackingCameraStateRepository;
import com.swiftletcare.backend.modules.birdtracking.repository.BirdTrackingRepository;
import com.swiftletcare.backend.modules.notification.service.DiscordNotificationService;
import com.swiftletcare.backend.modules.notification.service.WebSocketBroadcaster;
import com.swiftletcare.backend.modules.storage.service.MinioStorageService;

class BirdTrackingServiceTest {
    private static final String EVENT_ID = UUID.randomUUID().toString();
    private final List<Runnable> queuedTasks = new ArrayList<>();
    private final BirdTrackingRepository repository = mock(BirdTrackingRepository.class);
    private final BirdTrackingCameraStateRepository stateRepository =
            mock(BirdTrackingCameraStateRepository.class);
    private final WebSocketBroadcaster broadcaster = mock(WebSocketBroadcaster.class);
    private final DiscordNotificationService discord = mock(DiscordNotificationService.class);
    private final MinioStorageService storage = mock(MinioStorageService.class);
    private final TaskExecutor executor = queuedTasks::add;
    private final BirdTrackingLog event = BirdTrackingLog.builder().eventId(EVENT_ID)
            .cameraId("cam-01").eventType("THREAT_ALERT").description("Owl detected").build();
    private final BirdTrackingService service = new BirdTrackingService(repository,
            new ObjectMapper(), stateRepository, broadcaster, discord, storage, executor);

    {
        when(repository.findByEventId(EVENT_ID)).thenReturn(Optional.of(event));
        when(repository.save(any(BirdTrackingLog.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(storage.getPresignedImageUrl("alerts/2026-11-11/cam-01/" + EVENT_ID + ".jpg"))
                .thenReturn("https://images.example/alert.jpg");
    }

    @Test
    void imageDeliveryQueuesDiscordWithoutBlockingMqttAndDoesNotNotifySuccessfulDuplicate() {
        String payload = """
                {"eventId":"%s","snapshotKey":"alerts/2026-11-11/cam-01/%s.jpg"}
                """.formatted(EVENT_ID, EVENT_ID);
        service.process("swiftletcare/house-01/cam-01/alert-image", payload);

        assertEquals(1, queuedTasks.size());
        verifyNoInteractions(discord);

        when(discord.sendAlertWithImage("Owl detected", "https://images.example/alert.jpg"))
                .thenReturn(true);
        queuedTasks.remove(0).run();
        assertTrue(event.isDiscordTextNotified());
        assertTrue(event.isDiscordNotified());
        assertEquals(1, event.getDiscordAttempts());
        assertEquals("text and image accepted by Discord", event.getDiscordLastResult());

        service.process("swiftletcare/house-01/cam-01/alert-image", payload);
        assertTrue(queuedTasks.isEmpty());
        verify(discord, times(1))
                .sendAlertWithImage("Owl detected", "https://images.example/alert.jpg");
    }

    @Test
    void retriesFailedAlertWithImageAsSingleMessage() {
        String payload = """
                {"eventId":"%s","snapshotKey":"alerts/2026-11-11/cam-01/%s.jpg"}
                """.formatted(EVENT_ID, EVENT_ID);
        when(discord.sendAlertWithImage("Owl detected", "https://images.example/alert.jpg"))
                .thenReturn(false, true);

        service.process("swiftletcare/house-01/cam-01/alert-image", payload);
        queuedTasks.remove(0).run();
        assertFalse(event.isDiscordTextNotified());
        assertEquals(1, event.getDiscordAttempts());
        assertEquals("Discord rejected alert with image", event.getDiscordLastResult());

        service.process("swiftletcare/house-01/cam-01/alert-image", payload);
        queuedTasks.remove(0).run();
        assertTrue(event.isDiscordNotified());
        assertEquals(2, event.getDiscordAttempts());
        verify(discord, times(2))
                .sendAlertWithImage("Owl detected", "https://images.example/alert.jpg");
    }

    @Test
    void waitsForSnapshotBeforeSendingAlertTextAndImageTogether() {
        doReturn(Optional.empty()).doReturn(Optional.of(event))
                .when(repository).findByEventId(EVENT_ID);
        when(discord.sendAlertWithImage("Owl detected", "https://images.example/alert.jpg"))
                .thenReturn(true);

        String alertPayload = """
                {"eventId":"%s","class":"owl","confidence":0.9,"snapshotKey":null}
                """.formatted(EVENT_ID);
        service.process("swiftletcare/house-01/cam-01/alert", alertPayload);

        assertTrue(queuedTasks.isEmpty());
        assertEquals(0, event.getDiscordAttempts());
        verifyNoInteractions(discord);

        String imagePayload = """
                {"eventId":"%s","snapshotKey":"alerts/2026-11-11/cam-01/%s.jpg"}
                """.formatted(EVENT_ID, EVENT_ID);
        service.process("swiftletcare/house-01/cam-01/alert-image", imagePayload);
        assertEquals(1, queuedTasks.size());
        queuedTasks.remove(0).run();

        assertTrue(event.isDiscordTextNotified());
        assertTrue(event.isDiscordNotified());
        assertEquals(1, event.getDiscordAttempts());
        verify(discord, times(1))
                .sendAlertWithImage("Owl detected", "https://images.example/alert.jpg");
    }

    @Test
    void createsAnEyeCatchingAlertWithDetectionConfidence() {
        when(repository.findByEventId(EVENT_ID)).thenReturn(Optional.empty());
        String alertPayload = """
                {"eventId":"%s","class":"Owl","confidence":0.9,"snapshotKey":null}
                """.formatted(EVENT_ID);

        service.process("swiftletcare/house-01/cam-01/alert", alertPayload);

        ArgumentCaptor<BirdTrackingLog> savedEvent = ArgumentCaptor.forClass(BirdTrackingLog.class);
        verify(repository).saveAndFlush(savedEvent.capture());
        assertEquals("🚨 **CẢNH BÁO: Phát hiện Owl với độ tin cậy 90% — "
                        + "vui lòng kiểm tra snapshot bên dưới!**",
                savedEvent.getValue().getDescription());
        assertTrue(queuedTasks.isEmpty());
    }
}
