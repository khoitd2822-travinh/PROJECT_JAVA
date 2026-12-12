package com.swiftletcare.backend.modules.birdtracking.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.swiftletcare.backend.modules.birdtracking.entity.BirdTrackingLog;
import com.swiftletcare.backend.modules.birdtracking.entity.BirdTrackingCameraState;
import com.swiftletcare.backend.modules.birdtracking.repository.BirdTrackingCameraStateRepository;
import com.swiftletcare.backend.modules.birdtracking.repository.BirdTrackingRepository;
import com.swiftletcare.backend.modules.notification.service.AlertNotifier;
import com.swiftletcare.backend.modules.notification.service.WebSocketBroadcaster;
import com.swiftletcare.backend.modules.notification.service.DiscordNotificationService;
import com.swiftletcare.backend.modules.notification.service.TelegramNotificationService;
import com.swiftletcare.backend.modules.storage.service.MinioStorageService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.UUID;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.ObjIntConsumer;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/** Receives the contract emitted by the edge AI. eventId is the idempotency key. */
@Service
public class BirdTrackingService {
    private static final Logger log = LoggerFactory.getLogger(BirdTrackingService.class);
    private final BirdTrackingRepository repository;
    private final ObjectMapper objectMapper;
    private final BirdTrackingCameraStateRepository stateRepository;
    private final WebSocketBroadcaster broadcaster;
    private final MinioStorageService storageService;
    private final TaskExecutor notificationExecutor;
    private final ConcurrentHashMap<String, String> pendingImages = new ConcurrentHashMap<>();
    private final List<DeliveryChannel> channels;
    private final Set<String> notificationsInFlight = ConcurrentHashMap.newKeySet();

    public BirdTrackingService(BirdTrackingRepository repository, ObjectMapper objectMapper,
                               BirdTrackingCameraStateRepository stateRepository,
                               WebSocketBroadcaster broadcaster, TelegramNotificationService telegram,
                               DiscordNotificationService discord,
                               MinioStorageService storageService,
                               @Qualifier("notificationTaskExecutor") TaskExecutor notificationExecutor) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.stateRepository = stateRepository;
        this.broadcaster = broadcaster;
        this.storageService = storageService;
        this.notificationExecutor = notificationExecutor;
        this.channels = List.of(
                new DeliveryChannel(telegram,
                        BirdTrackingLog::isTelegramNotified, BirdTrackingLog::isTelegramTextNotified,
                        BirdTrackingLog::getTelegramAttempts,
                        BirdTrackingLog::setTelegramAttempts,
                        event -> event.setTelegramTextNotified(true),
                        (event, sent) -> event.setTelegramNotified(sent),
                        BirdTrackingLog::setTelegramLastResult),
                new DeliveryChannel(discord,
                        BirdTrackingLog::isDiscordNotified, BirdTrackingLog::isDiscordTextNotified,
                        BirdTrackingLog::getDiscordAttempts,
                        BirdTrackingLog::setDiscordAttempts,
                        event -> event.setDiscordTextNotified(true),
                        (event, sent) -> event.setDiscordNotified(sent),
                        BirdTrackingLog::setDiscordLastResult));
    }

    public void process(String topic, String payload) {
        try {
            String[] parts = topic.split("/");
            if (parts.length != 4 || !"swiftletcare".equals(parts[0])) {
                log.warn("Ignoring unsupported bird tracking topic {}", topic);
                return;
            }
            JsonNode body = objectMapper.readTree(payload);
            switch (parts[3]) {
                case "count" -> saveCount(parts[1], parts[2], body);
                case "alert" -> saveAlert(parts[1], parts[2], body);
                case "alert-image" -> updateImage(body);
                case "heartbeat" -> updateHeartbeat(parts[1], parts[2], body);
                case "status" -> updateStatus(parts[1], parts[2], body);
                default -> log.warn("Ignoring unsupported bird tracking message type {}", parts[3]);
            }
        } catch (JsonProcessingException | RuntimeException exception) {
            log.error("Cannot process bird tracking MQTT message on {}", topic, exception);
        }
    }

    private void saveCount(String houseId, String cameraId, JsonNode body) {
        String eventId = requiredEventId(body);
        if (repository.findByEventId(eventId).isPresent()) return;
        int current = requiredInt(body, "current");
        BirdTrackingLog logEntry = base(cameraId, eventId, body);
        logEntry.setTrackId(body.path("trackId").isLong() ? body.path("trackId").asLong() : null);
        logEntry.setInCount(requiredInt(body, "in"));
        logEntry.setOutCount(requiredInt(body, "out"));
        logEntry.setCurrentCount(current);
        logEntry.setBirdCount(current);
        logEntry.setEventType("COUNT_" + body.path("event").asText("UNKNOWN"));
        logEntry.setDescription("AI bird count event");
        if (saveIdempotently(logEntry)) {
            updateState(houseId, cameraId, body, true);
            broadcaster.broadcastBirdTracking(houseId, cameraId, Map.of("type", "count", "data", logEntry));
        }
    }

    private void saveAlert(String houseId, String cameraId, JsonNode body) {
        String eventId = requiredEventId(body);
        if (repository.findByEventId(eventId).isPresent()) return;
        BirdTrackingLog logEntry = base(cameraId, eventId, body);
        logEntry.setEventType("THREAT_ALERT");
        logEntry.setDescription(alertDescription(body));
        String payloadKey = body.path("snapshotKey").isNull() ? null : body.path("snapshotKey").asText(null);
        logEntry.setSnapshotKey(payloadKey != null ? payloadKey : pendingImages.remove(eventId));
        if (saveIdempotently(logEntry)) {
            broadcaster.broadcastAlert(logEntry);
            broadcaster.broadcastBirdTracking(houseId, cameraId, Map.of("type", "alert", "data", logEntry));
            notifyChannelsIfReady(logEntry);
        }
    }

    private void updateImage(JsonNode body) {
        String eventId = requiredEventId(body);
        String snapshotKey = body.path("snapshotKey").asText(null);
        if (snapshotKey == null || snapshotKey.isBlank()) throw new IllegalArgumentException("snapshotKey is required");
        repository.findByEventId(eventId).ifPresentOrElse(event -> {
            event.setSnapshotKey(snapshotKey);
            repository.save(event);
            notifyChannelsIfReady(event);
            broadcaster.broadcastBirdTracking(houseFor(event.getCameraId()), event.getCameraId(),
                    Map.of("type", "alert-image", "data", event));
        }, () -> {
            // MQTT can redeliver or clients can reconnect. Retain the image until its
            // alert arrives; the alert path consumes it without creating another event.
            pendingImages.put(eventId, snapshotKey);
            log.info("Stored pending alert image for eventId={}", eventId);
        });
    }

    private BirdTrackingLog base(String cameraId, String eventId, JsonNode body) {
        // Until a camera registry is introduced, the existing defaults remain explicit.
        Long farmId = body.path("farmId").asLong(1L);
        Long zoneId = body.path("zoneId").asLong(1L);
        return BirdTrackingLog.builder().farmId(farmId).zoneId(zoneId).cameraId(cameraId)
                .eventId(eventId).timestamp(parseTimestamp(body.path("ts").asText(null))).build();
    }

    private boolean saveIdempotently(BirdTrackingLog event) {
        try {
            repository.saveAndFlush(event);
            return true;
        } catch (DataIntegrityViolationException duplicate) {
            // Database unique constraint is authoritative when two consumers race.
            log.info("Duplicate bird event ignored: {}", event.getEventId());
            return false;
        }
    }

    private void updateHeartbeat(String houseId, String cameraId, JsonNode body) {
        updateState(houseId, cameraId, body, true);
        broadcaster.broadcastBirdTracking(houseId, cameraId, Map.of("type", "heartbeat", "data", body));
    }

    private void updateStatus(String houseId, String cameraId, JsonNode body) {
        updateState(houseId, cameraId, body, body.path("online").asBoolean(false));
        broadcaster.broadcastBirdTracking(houseId, cameraId, Map.of("type", "status", "data", body));
    }

    private void updateState(String houseId, String cameraId, JsonNode body, boolean online) {
        BirdTrackingCameraState state = stateRepository.findByCameraId(cameraId)
                .orElseGet(() -> BirdTrackingCameraState.builder().cameraId(cameraId).build());
        state.setHouseId(houseId);
        state.setFarmId(body.path("farmId").asLong(1L));
        state.setZoneId(body.path("zoneId").asLong(1L));
        state.setOnline(online);
        if (body.has("fps")) state.setFps(body.path("fps").asDouble());
        if (body.has("in")) state.setInCount(body.path("in").asInt());
        if (body.has("out")) state.setOutCount(body.path("out").asInt());
        if (body.has("current")) state.setCurrentCount(body.path("current").asInt());
        state.setLastSeen(parseTimestamp(body.path("ts").asText(null)));
        stateRepository.save(state);
    }

    private String houseFor(String cameraId) {
        BirdTrackingCameraState state = stateRepository.findByCameraId(cameraId).orElse(null);
        return state == null || state.getHouseId() == null ? "unknown" : state.getHouseId();
    }

    /** Each channel gets at most three attempts; accepted text is not resent while retrying its image. */
    private void notifyChannelsIfReady(BirdTrackingLog event) {
        if (!"THREAT_ALERT".equals(event.getEventType())) return;
        // Nothing to queue when every channel already succeeded or exhausted its attempts.
        if (channels.stream().noneMatch(channel -> channel.canRetry(event))) return;
        String eventId = event.getEventId();
        if (!notificationsInFlight.add(eventId)) return;
        try {
            notificationExecutor.execute(() -> deliverAlert(eventId));
        } catch (RuntimeException exception) {
            notificationsInFlight.remove(eventId);
            event.setTelegramLastResult("Notification queue unavailable");
            event.setDiscordLastResult("Notification queue unavailable");
            repository.save(event);
            log.error("Could not queue alert delivery for eventId={}: {}",
                    eventId, exception.getClass().getSimpleName());
        }
    }

    private void deliverAlert(String eventId) {
        boolean imageWasUnavailable = false;
        try {
            BirdTrackingLog event = repository.findByEventId(eventId).orElse(null);
            if (event == null || !"THREAT_ALERT".equals(event.getEventType())) return;

            imageWasUnavailable = event.getSnapshotKey() == null;
            for (DeliveryChannel channel : channels) {
                // One channel failing must not prevent delivery to the other.
                try {
                    deliverToChannel(channel, event);
                } catch (RuntimeException exception) {
                    channel.recordResult(event, "delivery processing failed");
                    log.error("{} delivery processing failed for eventId={}: {}",
                            channel.name(), eventId, exception.getClass().getSimpleName());
                }
            }
            repository.save(event);
        } catch (RuntimeException exception) {
            log.error("Alert delivery processing failed for eventId={}: {}",
                    eventId, exception.getClass().getSimpleName());
            try {
                repository.findByEventId(eventId).ifPresent(current -> {
                    current.setTelegramLastResult("Delivery processing failed");
                    current.setDiscordLastResult("Delivery processing failed");
                    repository.save(current);
                });
            } catch (RuntimeException persistenceException) {
                log.error("Could not save alert failure result for eventId={}: {}",
                        eventId, persistenceException.getClass().getSimpleName());
            }
        } finally {
            notificationsInFlight.remove(eventId);
            if (imageWasUnavailable) {
                try {
                    repository.findByEventId(eventId)
                            .filter(current -> current.getSnapshotKey() != null
                                    && channels.stream().anyMatch(channel -> channel.canRetry(current)))
                            .ifPresent(this::notifyChannelsIfReady);
                } catch (RuntimeException exception) {
                    log.error("Could not re-check alert image for eventId={}: {}",
                            eventId, exception.getClass().getSimpleName());
                }
            }
        }
    }

    /** Delivers one alert to one channel, honouring its attempt budget and partial success. */
    private void deliverToChannel(DeliveryChannel channel, BirdTrackingLog event) {
        String name = channel.name();
        if (!channel.canRetry(event)) return;

        channel.recordAttempt(event);
        String eventId = event.getEventId();

        if (!channel.textSent(event)) {
            if (!channel.notifier().sendText(event.getDescription())) {
                channel.recordResult(event, "rejected alert text");
                log.warn("{} text delivery failed for eventId={} (attempt {})",
                        name, eventId, channel.attempts(event));
                return;
            }
            channel.recordTextSent(event);
        }

        String snapshotKey = event.getSnapshotKey();
        if (snapshotKey == null) {
            channel.recordResult(event, "alert text accepted; waiting for image");
            return;
        }

        String imageUrl = storageService.getPresignedImageUrl(snapshotKey);
        if (imageUrl == null) {
            channel.recordResult(event, "text accepted; S3 presigned URL unavailable");
            log.warn("Cannot create {} image URL for eventId={} (attempt {})",
                    name, eventId, channel.attempts(event));
            return;
        }

        boolean imageSent = channel.notifier().sendImage(imageUrl);
        channel.markNotified(event, imageSent);
        channel.recordResult(event, imageSent
                ? "text and image accepted by " + name
                : "text accepted; " + name + " rejected image");
        if (!imageSent) log.warn("{} image delivery failed for eventId={} (attempt {})",
                name, eventId, channel.attempts(event));
    }

    private static int requiredInt(JsonNode body, String field) {
        if (!body.has(field) || !body.path(field).canConvertToInt()) throw new IllegalArgumentException(field + " is required");
        return body.path(field).asInt();
    }

    private static String alertDescription(JsonNode body) {
        String detectedClass = body.path("class").asText("động vật chưa xác định");
        if (detectedClass.isBlank()) detectedClass = "động vật chưa xác định";
        double confidence = body.path("confidence").asDouble(Double.NaN);
        String confidenceText = Double.isFinite(confidence) && confidence >= 0 && confidence <= 1
                ? String.format(Locale.ROOT, "%.0f%%", confidence * 100)
                : "không xác định";
        return "🚨 **CẢNH BÁO: Phát hiện " + detectedClass + " với độ tin cậy "
                + confidenceText + " — vui lòng kiểm tra snapshot bên dưới!**";
    }

    private static String requiredEventId(JsonNode body) {
        String value = body.path("eventId").asText(null);
        if (value == null) throw new IllegalArgumentException("eventId is required");
        UUID.fromString(value);
        return value;
    }

    private static LocalDateTime parseTimestamp(String value) {
        if (value == null || value.isBlank()) return LocalDateTime.now();
        try { return OffsetDateTime.parse(value).toLocalDateTime(); }
        catch (DateTimeParseException ignored) { return LocalDateTime.now(); }
    }

    /**
     * Binds one alert channel to the per-event persistence columns that track its
     * progress, so Telegram and Discord can retry independently.
     */
    private record DeliveryChannel(AlertNotifier notifier,
                                   Predicate<BirdTrackingLog> notifiedFlag,
                                   Predicate<BirdTrackingLog> textSentFlag,
                                   ToIntFunction<BirdTrackingLog> attemptsReader,
                                   ObjIntConsumer<BirdTrackingLog> attemptsWriter,
                                   Consumer<BirdTrackingLog> textSentMarker,
                                   ObjBooleanConsumer<BirdTrackingLog> notifiedWriter,
                                   BiConsumer<BirdTrackingLog, String> resultWriter) {

        private static final int MAX_ATTEMPTS = 3;

        String name() {
            return notifier.channelName();
        }

        int attempts(BirdTrackingLog event) {
            return attemptsReader.applyAsInt(event);
        }

        /** A channel stops retrying once it has succeeded or used its attempt budget. */
        boolean canRetry(BirdTrackingLog event) {
            return !notifiedFlag.test(event) && attemptsReader.applyAsInt(event) < MAX_ATTEMPTS;
        }

        boolean textSent(BirdTrackingLog event) {
            return textSentFlag.test(event);
        }

        void recordAttempt(BirdTrackingLog event) {
            attemptsWriter.accept(event, attemptsReader.applyAsInt(event) + 1);
            resultWriter.accept(event, "Sending");
        }

        void recordTextSent(BirdTrackingLog event) {
            textSentMarker.accept(event);
        }

        void recordResult(BirdTrackingLog event, String result) {
            resultWriter.accept(event, result);
        }

        void markNotified(BirdTrackingLog event, boolean sent) {
            notifiedWriter.accept(event, sent);
        }
    }

    /** Object-and-boolean consumer, so primitive booleans do not force boxing lambdas. */
    @FunctionalInterface
    private interface ObjBooleanConsumer<T> {
        void accept(T target, boolean value);
    }
}
