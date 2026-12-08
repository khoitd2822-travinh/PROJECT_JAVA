// src/lib/api.ts
import { mockHouses, mockDevices, SwiftletHouse, DeviceItem } from '../data/mockData';

const API_BASE_URL = process.env.NEXT_PUBLIC_API_URL || "http://localhost:8080/api/v1";
export function authHeaders(): HeadersInit {
  const token = typeof window === "undefined" ? null : localStorage.getItem("token");
  return {
    "Content-Type": "application/json",
    ...(token ? { Authorization: `Bearer ${token}` } : {}),
  };
}
export const authApi = {
  async register(body: { fullName: string; email: string; password: string }) {
    const res = await fetch(`${API_BASE_URL}/auth/register`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });
    const text = await res.text();
    if (!res.ok) throw new Error(text || "Đăng ký thất bại");
    return text;
  },
  async login(email: string, password: string) {
    const res = await fetch(`${API_BASE_URL}/auth/login`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ email, password }),
    });
    if (!res.ok) throw new Error("Sai email hoặc mật khẩu");
    return res.json() as Promise<{
      token: string;
      id: number;
      fullName: string;
      email: string;
      roles: string[];
    }>;
  },
};
export const telegramApi = {
  async linkStatus(): Promise<{ linked: boolean }> {
    const res = await fetch(`${API_BASE_URL}/notification/telegram/link-status`, {
      headers: authHeaders(),
    });
    if (!res.ok) throw new Error("Không kiểm tra được trạng thái Telegram");
    return res.json();
  },
  async createLinkCode(): Promise<{ code: string; expiresInSeconds: number }> {
    const res = await fetch(`${API_BASE_URL}/notification/telegram/link-code`, {
      method: "POST",
      headers: authHeaders(),
    });
    if (!res.ok) {
      const message = await res.text();
      throw new Error(message || "Không tạo được mã liên kết Telegram");
    }
    return res.json();
  },
  async unlink(): Promise<void> {
    const res = await fetch(`${API_BASE_URL}/notification/telegram/link`, {
      method: "DELETE",
      headers: authHeaders(),
    });
    if (!res.ok) throw new Error("Không thể ngắt liên kết Telegram");
  },
};
export const discordApi = {
  async linkStatus(): Promise<{ linked: boolean }> {
    const res = await fetch(`${API_BASE_URL}/notification/discord/link-status`, {
      headers: authHeaders(),
    });
    if (!res.ok) throw new Error("Không kiểm tra được trạng thái Discord");
    return res.json();
  },
  async createLinkCode(): Promise<{ code: string; expiresInSeconds: number }> {
    const res = await fetch(`${API_BASE_URL}/notification/discord/link-code`, {
      method: "POST",
      headers: authHeaders(),
    });
    if (!res.ok) {
      const message = await res.text();
      throw new Error(message || "Không tạo được mã liên kết Discord");
    }
    return res.json();
  },
  async unlink(): Promise<void> {
    const res = await fetch(`${API_BASE_URL}/notification/discord/link`, {
      method: "DELETE",
      headers: authHeaders(),
    });
    if (!res.ok) throw new Error("Không thể ngắt liên kết Discord");
  },
};
export const houseApi = {
  getHouses: async (): Promise<SwiftletHouse[]> => mockHouses,
};
export const farmApi = {
  async getDevices(farmId = 1, zoneId = 1) {
    const res = await fetch(
      `${API_BASE_URL}/farm/devices?farmId=${farmId}&zoneId=${zoneId}`,
      { headers: authHeaders() }
    );
    if (!res.ok) throw new Error("Không tải được thiết bị");
    return res.json();
  },
  async control(deviceId: number, command: "ON" | "OFF") {
    const res = await fetch(`${API_BASE_URL}/farm/devices/control`, {
      method: "POST",
      headers: authHeaders(),
      body: JSON.stringify({ deviceId, command }),
    });
    if (!res.ok) throw new Error("Gửi lệnh thất bại");
    return res.json();
  },
};
export const telemetryApi = {
  async latest(farmId = 1, zoneId = 1) {
    const res = await fetch(
      `${API_BASE_URL}/telemetry/latest?farmId=${farmId}&zoneId=${zoneId}`,
      {
        headers: authHeaders(),
        cache: "no-store",
      }
    );

    if (!res.ok) {
      throw new Error(`Không lấy được dữ liệu mới nhất: ${res.status}`);
    }

    const result = await res.json();

    return typeof result.data === "string"
      ? JSON.parse(result.data)
      : result.data;
  },

  async history(farmId = 1, zoneId = 1, range = "24h") {
    const res = await fetch(
      `${API_BASE_URL}/telemetry/history?farmId=${farmId}&zoneId=${zoneId}&range=${range}`,
      { headers: authHeaders() }
    );

    if (!res.ok) {
      throw new Error("Không tải được lịch sử");
    }

    return res.json();
  },
};
export const birdApi = {
  async logs(farmId = 1, zoneId = 1) {
    const res = await fetch(
      `${API_BASE_URL}/bird-tracking/logs?farmId=${farmId}&zoneId=${zoneId}`,
      { headers: authHeaders() }
    );
    if (!res.ok) throw new Error("Không tải được log chim");
    return res.json();
  },
};