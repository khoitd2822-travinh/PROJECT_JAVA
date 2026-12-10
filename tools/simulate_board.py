"""Simulator cho board ESP32 khi khong co phan cung thuc.

Phat telemetry, heartbeat va trang thai online len MQTT dung theo contract cua
firmware/esp32-main (topic + ten truong + gia tri), de dashboard co so lieu live.
Nhan ca lenh dieu khien tren swiftlet/command/1/1 va tra ACK tren
swiftlet/ack/1/1, nen nut Bat/Tat/Tu dong tren dashboard van bao "Applied".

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
COMMAND_TOPIC = f"swiftlet/command/{FARM_ID}/{ZONE_ID}"
ACK_TOPIC = f"swiftlet/ack/{FARM_ID}/{ZONE_ID}"

# Firmware tu choi lenh co expiry xa hon 330s so voi dong ho board.
MAX_EXPIRY_MS = 330_000

# Trung voi TARGETS[] trong firmware, thu tu nay quan trong.
TARGETS = ["fan", "fan_smoke", "mist", "heat", "alarm"]


# Nguong AUTO, chep tu firmware/esp32-main/include/thresholds.h. Dung
# hysteresis (bat va tat o hai muc khac nhau) giong firmware de relay khong
# bat/tat lien tuc quanh mot gia tri.
HEAT_ON_BELOW = 33.5
HEAT_OFF_ABOVE = 34.0
FAN_ON_ABOVE = 34.0
FAN_OFF_BELOW = 33.5
MIST_ON_BELOW = 70.0
MIST_OFF_ABOVE = 73.0
GAS_ON_ABOVE = 1500
GAS_OFF_BELOW = 1300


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
        # Dashboard bam Bat/Tat se gui lenh xuong day; board that ack de backend
        # danh dau "Applied". Thieu phan nay thi nut dieu khien quay mai.
        self.client.on_message = self._on_message
        # Cache chong lap lenh, giong CommandResult[] trong firmware.
        self._commands: dict[str, dict] = {}
        # So do moi nhat, de _evaluate_auto() tinh lai relay theo nguong.
        self._last_reading: dict | None = None

    def _status_payload(self, online: bool) -> str:
        return json.dumps(
            {"boardId": BOARD_ID, "bootId": self.boot_id, "online": online}
        )

    def _on_connect(self, client, userdata, flags, reason_code, properties=None) -> None:
        if reason_code == 0:
            print(f"[SIM] Da ket noi MQTT {self.host}:{self.port}")
            self.publish_status(True)
            client.subscribe(COMMAND_TOPIC, qos=1)
            print(f"[SIM] Dang nhan lenh dieu khien tren {COMMAND_TOPIC}")
        else:
            print(f"[SIM] Ket noi MQTT that bai: {reason_code}")

    def _publish_ack(
        self,
        command_id: str,
        target: str,
        success: bool,
        state: int,
        mode: str,
        message: str = "OK",
    ) -> None:
        payload = {
            "commandId": command_id,
            "boardId": BOARD_ID,
            "target": target,
            "success": success,
            "state": state,
            "mode": mode,
            "message": message,
        }
        self.client.publish(ACK_TOPIC, json.dumps(payload), qos=1)
        print(f"[SIM] ACK {target} success={success} state={state} mode={mode} {message}")

    def _evaluate_auto(self, target: str) -> None:
        """Ban rut gon cua evaluateAuto() trong firmware: chi tinh lai relay
        vua duoc chuyen ve AUTO, dua tren so do moi nhat."""
        snapshot = self._last_reading or {}
        temperature = snapshot.get("temp")
        humidity = snapshot.get("hum")
        gas = snapshot.get("gasRaw")

        if target == "fan" and temperature is not None:
            if temperature >= FAN_ON_ABOVE:
                self.relays[target] = 1
            elif temperature <= FAN_OFF_BELOW:
                self.relays[target] = 0
        elif target == "fan_smoke" and gas is not None:
            if gas >= GAS_ON_ABOVE:
                self.relays[target] = 1
            elif gas <= GAS_OFF_BELOW:
                self.relays[target] = 0
        elif target == "mist" and humidity is not None:
            if humidity <= MIST_ON_BELOW:
                self.relays[target] = 1
            elif humidity >= MIST_OFF_ABOVE:
                self.relays[target] = 0
        elif target == "heat" and temperature is not None:
            if temperature <= HEAT_ON_BELOW:
                self.relays[target] = 1
            elif temperature >= HEAT_OFF_ABOVE:
                self.relays[target] = 0
        elif target == "alarm" and gas is not None:
            if gas >= GAS_ON_ABOVE:
                self.relays[target] = 1
            elif gas <= GAS_OFF_BELOW:
                self.relays[target] = 0

    def _on_message(self, client, userdata, msg) -> None:
        if msg.topic != COMMAND_TOPIC:
            return
        try:
            cmd = json.loads(msg.payload.decode("utf-8"))
        except (ValueError, UnicodeDecodeError):
            return

        command_id = str(cmd.get("commandId", ""))
        target = str(cmd.get("target", ""))
        action = str(cmd.get("action", ""))
        mode = str(cmd.get("mode", ""))
        if cmd.get("boardId") != BOARD_ID:
            return

        # Lenh lap lai: tra lai ket qua cu thay vi ap dung lan hai.
        cached = self._commands.get(command_id)
        if cached:
            self._publish_ack(command_id, target, True, cached["state"], cached["mode"], "DUPLICATE")
            return

        if target not in self.relays:
            self._publish_ack(command_id, target, False, -1, "UNKNOWN", "Unsupported target")
            return

        expires_at = cmd.get("expiresAt")
        if not isinstance(expires_at, int):
            self._publish_ack(command_id, target, False, -1, "UNKNOWN", "Missing expiresAt")
            return
        now_ms = int(time.time() * 1000)
        if expires_at <= now_ms:
            self._publish_ack(command_id, target, False, -1, "UNKNOWN", "Command expired")
            return
        if expires_at - now_ms > MAX_EXPIRY_MS:
            self._publish_ack(command_id, target, False, -1, "UNKNOWN", "Invalid expiry")
            return

        if action == "OVERRIDE":
            requested = cmd.get("state")
            if requested not in (0, 1):
                self._publish_ack(command_id, target, False, -1, "UNKNOWN", "Invalid state")
                return
            if mode and mode != "MANUAL":
                self._publish_ack(command_id, target, False, -1, "UNKNOWN", "Override requires MANUAL")
                return
            self.relays[target] = requested
            self.modes[target] = "MANUAL"
        elif action == "SET_MODE":
            if mode not in ("AUTO", "MANUAL"):
                self._publish_ack(command_id, target, False, -1, "UNKNOWN", "Invalid mode")
                return
            self.modes[target] = mode
        else:
            self._publish_ack(command_id, target, False, -1, "UNKNOWN", "Unsupported action")
            return

        # Dat che do AUTO phai de board tu tinh lai relay theo nguong, dung nhu
        # evaluateAuto() trong firmware. Khong lam viec nay thi relay giu mai
        # trang thai cua lan bam tay truoc do.
        if action == "SET_MODE" and self.modes[target] == "AUTO":
            self._evaluate_auto(target)

        state = self.relays[target]
        self._commands[command_id] = {"state": state, "mode": self.modes[target], "at": now_ms}
        # Giu cache gon: firmware chi giu CACHE_SIZE lenh gan nhat.
        if len(self._commands) > 16:
            oldest = min(self._commands, key=lambda k: self._commands[k]["at"])
            self._commands.pop(oldest, None)

        self._publish_ack(command_id, target, True, state, self.modes[target])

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
        snapshot = self.build_telemetry()
        self._last_reading = snapshot
        self.client.publish(TELEMETRY_TOPIC, json.dumps(snapshot), qos=1)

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
