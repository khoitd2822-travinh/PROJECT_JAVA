"use client";

import { useEffect, useState } from "react";
import { discordApi } from "../lib/api";

export default function DiscordNotificationSettings() {
  const [linked, setLinked] = useState(false);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [code, setCode] = useState("");
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");

  useEffect(() => {
    let active = true;
    discordApi
      .linkStatus()
      .then((status) => {
        if (active) setLinked(status.linked);
      })
      .catch((cause) => {
        if (active) setError(cause instanceof Error ? cause.message : "Không tải được trạng thái Discord");
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, []);

  async function createCode() {
    setBusy(true);
    setError("");
    setMessage("");
    try {
      const result = await discordApi.createLinkCode();
      setCode(result.code);
      setMessage(`Mã có hiệu lực trong ${Math.floor(result.expiresInSeconds / 60)} phút.`);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Không tạo được mã liên kết");
    } finally {
      setBusy(false);
    }
  }

  async function unlink() {
    setBusy(true);
    setError("");
    setMessage("");
    try {
      await discordApi.unlink();
      setLinked(false);
      setCode("");
      setMessage("Đã ngắt liên kết. Bạn sẽ không nhận cảnh báo Discord nữa.");
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Không ngắt được liên kết");
    } finally {
      setBusy(false);
    }
  }

  async function checkLinkStatus() {
    setBusy(true);
    setError("");
    try {
      const status = await discordApi.linkStatus();
      setLinked(status.linked);
      if (status.linked) {
        setCode("");
        setMessage("Đã liên kết thành công. Cảnh báo sẽ được gửi qua Discord DM.");
      } else {
        setMessage("Chưa nhận được liên kết. Hãy dùng lệnh /link trên Discord rồi thử lại.");
      }
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Không kiểm tra được trạng thái liên kết");
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="panel" style={{ maxWidth: 720 }}>
      <div className="panel-heading">
        <div>
          <h3>Thông báo Discord</h3>
          <p>Liên kết Discord để nhận cảnh báo và hình ảnh từ hệ thống.</p>
        </div>
      </div>

      {loading ? <p>Đang tải trạng thái liên kết...</p> : null}
      {!loading && linked ? (
        <>
          <p>Discord đã được liên kết với tài khoản này.</p>
          <button type="button" onClick={unlink} disabled={busy} className="text-button">
            {busy ? "Đang xử lý..." : "Ngắt liên kết"}
          </button>
        </>
      ) : null}
      {!loading && !linked ? (
        <>
          <p>
            Tạo mã tại đây, mở một server đã thêm bot SwiftletCare rồi dùng lệnh{" "}
            <strong>/link</strong> với mã vừa tạo. Mỗi mã chỉ dùng được một lần.
          </p>
          <button type="button" onClick={createCode} disabled={busy} className="text-button">
            {busy ? "Đang tạo..." : "Tạo mã liên kết"}
          </button>
          {code ? (
            <>
              <p style={{ fontSize: 20, fontWeight: 700, letterSpacing: 2, margin: "16px 0 4px" }}>
                {code}
              </p>
              <button type="button" onClick={checkLinkStatus} disabled={busy} className="text-button">
                Kiểm tra liên kết
              </button>
            </>
          ) : null}
        </>
      ) : null}
      {message ? <p role="status">{message}</p> : null}
      {error ? <p role="alert" style={{ color: "#b91c1c" }}>{error}</p> : null}
    </section>
  );
}
