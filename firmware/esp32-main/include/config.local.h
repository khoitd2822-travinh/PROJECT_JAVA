#pragma once

// ==============================================================================
// SwiftletCare - Config LOCAL cho may nay (KHONG commit len Git).
// ------------------------------------------------------------------------------
// File nay duoc tu dong sinh/cap nhat boi:
//   - firmware/scripts/setup_local_config.py
//   - PlatformIO pre-build hook (firmware/scripts/pio_auto_local_config.py)
// Da nam trong .gitignore nen KHONG bi day len GitHub.
// ==============================================================================

#ifndef WIFI_SSID
#define WIFI_SSID "VND_5G"
#endif

#ifndef WIFI_PASSWORD
#define WIFI_PASSWORD "12346789"
#endif

#ifndef MQTT_HOST
#define MQTT_HOST "192.168.1.65"
#endif

#ifndef MQTT_PORT
#define MQTT_PORT 1883
#endif
