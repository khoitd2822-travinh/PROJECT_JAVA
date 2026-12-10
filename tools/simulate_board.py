"""Simulator cho board ESP32 khi khong co phan cung thuc.

Phat telemetry, heartbeat va trang thai online len MQTT dung theo contract cua
firmware/esp32-main (topic + ten truong + gia tri), de dashboard co so lieu live.

Cach dung:
    python tools/simulate_board.py
    python tools/simulate_board.py --host 192.168.1.21 --interval 2
    python tools/simulate_board.py --offline   # ngat ket noi de thu canh bao

Ctrl+C de dung. Tham so --boot-id doi moi lan chay, giong ESP32 reboot that.
"""

from __future__ import annotations

import argparse
import json
import math
import random
import signal
import sys
import time
import uuid

try:
    import paho.mqtt.client as mqtt
except ImportError:
    sys.exit("Thieu paho-mqtt. Cai bang: pip install paho-mqtt")

# Cac gia tri nay phai khop firmware/esp32-main/include/config.h
BOARD_ID = "ESP32_ZONE_1"
FARM_ID = 1
ZONE_ID = 1

TELEMETRY_TOPIC = f"swiftlet/telemetry/{FARM_ID}/{ZONE_ID}"
HEARTBEAT_TOPIC = f"swiftlet/heartbeat/{FARM_ID}/{ZONE_ID}"
STATUS_TOPIC = f"swiftlet/status/{FARM_ID}/{ZONE_ID}"

# Trung voi TARGETS[] trong firmware, thu tu nay quan trong.
TARGETS = ["fan", "fan_smoke", "mist", "heat", "alarm"]


def iso_now() -> str:
    return time.strftime("%Y-%m-%dT%H:%M:%S%z")


class BoardSimulator:
    def __init__(self, host: str, port: int, interval: float) -> None:
        self.host = host
        self.port = port
        self.interval = interval
        self.boot_id = str(uuid.uuid4())
        self.heartbeat_seq = 0
        self.relays = {target: 0 for target in TARGETS}
        self.modes = {target: "AUTO" for target in TARGETS}
        # Sai so ngau nhien quanh gia tri trung binh de bieu do co dao dong.
        self.temp_base = 28.5
        self.hum_base = 76.0
        self.light_base = 320.0
        self.gas_base = 180

        self.client = mqtt.Client(
            mqtt.CallbackAPIVersion.VERSION2,
            client_id=f"swiftlet-sim-{self.boot_id[:8]}",
        )
        self.client.will_set(STATUS_TOPIC, self._status_payload(False), qos=1, retain=True)
        self.client.on_connect = self._on_connect

    def _status_payload(self, online: bool) -> str:
        return json.dumps(
            {"boardId": BOARD_ID, "bootId": self.boot_id, "online": online}
        )

    def _on_connect(self, client, userdata, flags, reason_code, properties=None) -> None:
        if reason_code == 0:
            print(f"[SIM] Da ket noi MQTT {self.host}:{self.port}")
            self.publish_status(True)
        else:
            print(f"[SIM] Ket noi MQTT that bai: {reason_code}")

    def connect(self) -> None:
        self.client.connect(self.host, self.port, keepalive=30)
        self.client.loop_start()

    def disconnect(self) -> None:
        # Publish online=false truoc khi cat de dashboard biet board da tat.
        self.publish_status(False)
        time.sleep(0.3)
        self.client.loop_stop()
        self.client.disconnect()

    def publish_status(self, online: bool) -> None:
        self.client.publish(STATUS_TOPIC, self._status_payload(online), qos=1, retain=True)

    def _jitter(self, base: float, spread: float) -> float:
        """Dao dong cham quanh gia tri goc, mem mai nhu cam bien that."""
        return base + math.sin(time.time() / 45.0) * spread + random.uniform(-spread / 3, spread / 3)

    def build_telemetry(self) -> dict:
        temperature = round(self._jitter(self.temp_base, 0.6), 2)
        humidity = round(self._jitter(self.hum_base, 1.5), 2)
        light = int(max(0, self._jitter(self.light_base, 25)))

        return {
            "boardId": BOARD_ID,
            "deviceId": BOARD_ID,
            "bootId": self.boot_id,
            "farmId": FARM_ID,
            "zoneId": ZONE_ID,
            "temp": temperature,
            "hum": humidity,
            "light": light,
            "gasRaw": self.gas_base + random.randint(-6, 6),
            "clockReady": True,
            "relays": dict(self.relays),
            "modes": dict(self.modes),
            # co2 = false giong firmware: chua co cong thuc CO2 duoc xac nhan.
            "valid": {"temp": True, "hum": True, "light": True, "co2": False},
            "timestamp": iso_now(),
        }

    def publish_telemetry(self) -> None:
        payload = json.dumps(self.build_telemetry())
        self.client.publish(TELEMETRY_TOPIC, payload, qos=1)

    def publish_heartbeat(self) -> None:
        self.heartbeat_seq += 1
        # Firmware that builds heartbeat bang fillSnapshot(), tuc la gui day du
        # gia tri cam bien chu khong chi moi tin hieu song. Backend dung cung mot
        # duong xu ly cho ca hai topic, nen heartbeat thieu truong se ghi de
        # telemetry that bang gia tri null.
        payload = self.build_telemetry()
        payload["seq"] = self.heartbeat_seq
        payload["uptimeMs"] = int(time.time() * 1000) % 2_000_000_000
        self.client.publish(HEARTBEAT_TOPIC, json.dumps(payload), qos=1)

    def run(self) -> None:
        self.connect()
        time.sleep(0.8)
        print(f"[SIM] bootId={self.boot_id}")
        print(f"[SIM] Phat len {TELEMETRY_TOPIC} moi {self.interval}s. Ctrl+C de dung.")
        try:
            while True:
                self.publish_telemetry()
                self.publish_heartbeat()
                print(
                    f"[SIM] telemetry gui di "
                    f"(nhiet do {self.temp_base:.1f}C, do am {self.hum_base:.0f}%)"
                )
                time.sleep(self.interval)
        except KeyboardInterrupt:
            print("\n[SIM] Dang dung...")
        finally:
            self.disconnect()
            print("[SIM] Da phat online=false va ngat ket noi.")


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Gia lap board ESP32 de bom telemetry vao MQTT cho dashboard."
    )
    parser.add_argument("--host", default="localhost", help="MQTT broker host (mac dinh localhost)")
    parser.add_argument("--port", type=int, default=1883, help="MQTT broker port (mac dinh 1883)")
    parser.add_argument(
        "--interval",
        type=float,
        default=2.0,
        help="So giay giua hai lan gui (mac dinh 2.0, khop firmware)",
    )
    args = parser.parse_args()

    simulator = BoardSimulator(args.host, args.port, args.interval)

    # Cho phep tat gon bang SIGTERM (docker/systemd) nhu Ctrl+C.
    signal.signal(signal.SIGTERM, lambda *_: (_ for _ in ()).throw(KeyboardInterrupt))

    simulator.run()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
