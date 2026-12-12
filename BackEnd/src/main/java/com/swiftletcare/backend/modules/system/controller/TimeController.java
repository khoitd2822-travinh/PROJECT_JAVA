package com.swiftletcare.backend.modules.system.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

/**
 * Exposes the server clock so ESP32 boards can set their time even when the
 * local network blocks NTP (common on corporate Wi-Fi).
 *
 * <p>Without a clock the firmware refuses every actuation command with
 * "Clock not synchronized", so a blocked NTP port made the control buttons dead
 * even though MQTT was working.
 */
@RestController
@RequestMapping("/api/v1/system")
public class TimeController {

    @GetMapping(value = "/time", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> time() {
        Instant now = Instant.now();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of(
                        "epochMillis", now.toEpochMilli(),
                        "epochSeconds", now.getEpochSecond(),
                        "iso", now.toString()));
    }
}
