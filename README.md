<div align="center">

# 🐦 SwiftletCare

### Hệ thống tự động hóa điều khiển môi trường và giám sát sức khỏe nhà yến đa phương thức

_An Automated Environmental Control and Multi-Modal Health Monitoring System for Swiftlet Farming_

![Java](https://img.shields.io/badge/Java-21-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.3.4-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)
![Next.js](https://img.shields.io/badge/Next.js-14-000000?style=for-the-badge&logo=nextdotjs&logoColor=white)
![TypeScript](https://img.shields.io/badge/TypeScript-3178C6?style=for-the-badge&logo=typescript&logoColor=white)
![Python](https://img.shields.io/badge/Python_AI-3776AB?style=for-the-badge&logo=python&logoColor=white)
![ESP32](https://img.shields.io/badge/ESP32-E7352C?style=for-the-badge&logo=espressif&logoColor=white)

**Giám sát môi trường · Điều khiển thiết bị · Camera AI · Đếm chim vào/ra · Cảnh báo Discord**

</div>

---

## 📖 Giới thiệu

**SwiftletCare** là dự án kết hợp **IoT và trí tuệ nhân tạo**, hỗ trợ theo dõi môi trường và hoạt động trong nhà yến trên một nền tảng web.

Hệ thống thu thập dữ liệu cảm biến, điều khiển thiết bị tự động hoặc thủ công, đồng thời sử dụng camera AI để đếm chim vào/ra và phát hiện một số đối tượng nguy cơ như **cú, chuột, rắn**.

Dự án hướng tới giảm thao tác kiểm tra thủ công, lưu lại lịch sử vận hành và hỗ trợ người quản lý tiếp nhận cảnh báo kịp thời.

> Phiên bản hiện tại tập trung vào giám sát môi trường và hình ảnh. Phân tích âm thanh, chẩn đoán bệnh và ứng dụng mobile hoàn chỉnh là các hướng phát triển tiếp theo.

---

## ✨ Tính năng nổi bật

### 🌡️ Giám sát môi trường

- Theo dõi nhiệt độ, độ ẩm, ánh sáng và giá trị khí thô.
- Hiển thị dữ liệu mới nhất và biểu đồ lịch sử.
- Nhận biết thiết bị mất kết nối hoặc dữ liệu đã cũ.
- Lưu dữ liệu cảm biến theo thời gian bằng TimescaleDB.

### ⚙️ Điều khiển thiết bị

- Điều khiển quạt thông gió, quạt hút khói, phun sương, sưởi và còi.
- Hỗ trợ **ON/OFF/AUTO/MANUAL** cho từng đầu ra.
- Chạy quy tắc tự động trực tiếp trên ESP32.
- Theo dõi lệnh bằng mã riêng, thời hạn và phản hồi **ACK**.
- Kiểm tra lệnh trùng và từ chối lệnh hết hạn.

### 📷 Camera AI

- Xem video có khung nhận diện và đường đếm.
- Nhận diện, theo dõi và đếm chim đi qua đường đếm.
- Phát hiện đối tượng nguy cơ và lưu ảnh sự kiện.
- Tra cứu lịch sử, lọc sự kiện và xem ảnh đính kèm.

### 🔔 Cảnh báo và tài khoản

- Đăng ký, đăng nhập bằng email.
- Xác thực JWT và kiểm tra vai trò người dùng.
- Liên kết tài khoản Discord để nhận cảnh báo.
- Cấp đường dẫn xem ảnh có thời hạn.

---

## 🏗️ Kiến trúc hệ thống

```text
   Cảm biến môi trường                    ESP32-CAM
           │                                  │
           ▼                                  ▼
      ESP32 chính                         Python AI
       │       │                         │         │
       │       └── Điều khiển đầu ra     │         └── Video AI
       │                                 │                 │
       └──────────── MQTT ───────────────┘                 │
                       │                                   │
                       ▼                                   │
                Spring Boot Backend                        │
                 │       │       │                         │
                 ▼       ▼       ▼                         │
            TimescaleDB Redis  Kho ảnh S3                   │
                       │                                   │
                       ▼                                   ▼
                  Web Dashboard ◄──────────────────────────┘
                       │
                 Theo dõi / Điều khiển

       Backend ── Cảnh báo ──► Discord
```

**ESP32 chính** phụ trách cảm biến và điều khiển. **ESP32-CAM** cung cấp hình ảnh, còn **Python AI** thực hiện nhận diện và đếm. Backend quản lý dữ liệu, lệnh và thông báo; dashboard tập trung các chức năng cho người dùng.

---

## 🧰 Công nghệ sử dụng

| Thành phần                  | Công nghệ                                              |
| --------------------------- | ------------------------------------------------------ |
| **Frontend**                | Next.js 14, React, TypeScript, Tailwind CSS, Recharts  |
| **Backend**                 | Java 21, Spring Boot, Spring Security, Spring Data JPA |
| **Database**                | PostgreSQL, TimescaleDB                                |
| **Dữ liệu mới nhất**        | Redis                                                  |
| **Giao tiếp thiết bị**      | MQTT, EMQX                                             |
| **Kênh cập nhật trực tiếp** | Spring WebSocket, STOMP                                |
| **AI**                      | Python, Ultralytics YOLO, ByteTrack, OpenCV            |
| **Firmware**                | C++, Arduino framework, PlatformIO                     |
| **Lưu ảnh**                 | RustFS (tương thích S3), MinIO SDK                     |
| **Thông báo**               | Discord Bot API (JDA)                                  |
| **Hạ tầng local**           | Docker Compose                                         |

---

## 🔌 Phần cứng

| Thành phần        | Vai trò                                           |
| ----------------- | ------------------------------------------------- |
| **ESP32 chính**   | Đọc cảm biến, giao tiếp MQTT và điều khiển đầu ra |
| **ESP32-CAM**     | Cung cấp ảnh và video qua mạng                    |
| **SHT31**         | Đo nhiệt độ, độ ẩm                                |
| **BH1750**        | Đo ánh sáng                                       |
| **MQ135**         | Cung cấp giá trị khí dạng ADC thô                 |
| **Module đầu ra** | Điều khiển các thiết bị môi trường                |

Điều khiển tự động nằm trên ESP32 nên có thể tiếp tục hoạt động khi mất kết nối Backend, nếu bo mạch và cảm biến vẫn hoạt động.

---

## 📂 Cấu trúc mã nguồn

```text
PROJECT_JAVA/
├── BackEnd/              # Xử lý nghiệp vụ, dữ liệu và thông báo
├── FrontEnd/             # Dashboard quản lý
├── ai/                   # Camera AI, đếm chim và cảnh báo
├── firmware/
│   ├── esp32-main/       # Firmware cảm biến và điều khiển
│   ├── esp32-cam/        # Firmware camera
│   └── scripts/          # Công cụ cấu hình và nạp firmware
├── docker/               # MQTT, database, Redis và kho ảnh
├── docs/                 # Tài liệu kỹ thuật
├── MobileApp/            # Khung phát triển ứng dụng mobile
├── start_system.py       # Điều phối khởi động local
├── start.bat
├── start.ps1
└── start.sh
```

---

## 🚀 Khởi chạy cơ bản

### Yêu cầu

- Java JDK 21.
- Node.js 20 và npm.
- Python 3.10 trở lên.
- Docker và Docker Compose.
- PlatformIO nếu cần biên dịch hoặc nạp firmware.
- Model phù hợp tại `ai/models/best.pt` để chạy nhận diện.

### Khởi động hệ thống

Tại thư mục gốc của project:

**Windows:**

```powershell
.\start.bat
```

**Linux/macOS:**

```bash
bash start.sh
```

**Hoặc chạy trực tiếp:**

```bash
python start_system.py
```

Kiểm tra môi trường:

```bash
python start_system.py --check
```

Trình khởi động hỗ trợ chuẩn bị dịch vụ và cấu hình thiết bị. Cần thiết lập thông tin môi trường phù hợp; khả năng tự động phụ thuộc máy chạy, mạng và phần cứng.

### Địa chỉ mặc định

| Thành phần | Địa chỉ                               |
| ---------- | ------------------------------------- |
| Dashboard  | `http://localhost:3000`               |
| Backend    | `http://localhost:8080`               |
| Video AI   | `http://127.0.0.1:8090/stream`        |
| Camera gốc | `http://swiftlet-cam.local:81/stream` |

Nếu cổng 3000 đang bị một ứng dụng khác chiếm, trình khởi động tự chọn cổng trống
kế tiếp (3002, 3003, …) và in ra URL thật ở bảng tổng kết, ví dụ
`Web Dashboard : http://localhost:3002`. Hãy dùng đúng URL mà nó in ra.

### Cho thành viên khác trong LAN truy cập

Dashboard không khóa vào `localhost`: nó tự gọi backend theo đúng hostname mà trình
duyệt đang mở, nên máy khác trong cùng mạng Wi-Fi vào được bằng IP LAN của máy chủ.

1. Tìm IP LAN của máy chủ (ví dụ `192.168.1.21`):

   ```powershell
   ipconfig
   ```

2. Mở trên máy thành viên: `http://192.168.1.21:<cổng dashboard>`.
3. Mỗi thành viên tự đăng ký tài khoản riêng ở trang **Đăng ký**, hoặc dùng chung
   một tài khoản. Mọi tài khoản đăng ký mới đều nhận vai trò `ROLE_OWNER` và vào
   được dashboard, điều khiển thiết bị và xem telemetry.

Nếu máy khác không vào được, kiểm tra Windows Firewall đang cho phép cổng dashboard
và `8080`. Dữ liệu seed (khu nuôi + 5 thiết bị mặc định) được tạo tự động khi khởi
động, nên dashboard không còn trống sau lần chạy đầu.

### Chạy thử khi chưa có phần cứng ESP32

`tools/simulate_board.py` giả lập board ESP32 và bơm telemetry vào MQTT đúng theo
contract của firmware (cùng topic, cùng tên trường, cùng `boardId`), nên dashboard
hiển thị số liệu live mà không cần cắm mạch.

```bash
pip install paho-mqtt
python tools/simulate_board.py
python tools/simulate_board.py --host 192.168.1.21 --interval 1.5
```

Ctrl+C để dừng; simulator sẽ phát `online=false` trước khi ngắt để dashboard biết
board đã tắt. Lưu ý: chỉ chạy simulator khi **không** có ESP32 thật đang gửi dữ liệu,
vì cả hai dùng cùng `boardId` và sẽ ghi đè lên nhau.

Thông tin cấu hình tham khảo tại `BackEnd/.env.example` và `ai/.env.example`. Không đưa token, mật khẩu hoặc khóa truy cập thật lên repository.

### Cấu hình thông báo (Telegram và Discord)

Cả hai kênh đều **tuỳ chọn**. Chép `BackEnd/.env.example` thành `BackEnd/.env` rồi
điền những gì bạn cần; kênh nào không có token thì tự động tắt và backend vẫn khởi
động bình thường (telemetry, điều khiển thiết bị và dashboard không bị ảnh hưởng).

```bash
cp BackEnd/.env.example BackEnd/.env
```

- **Telegram**: tạo bot với `@BotFather`, đặt `TELEGRAM_BOT_TOKEN`.
  Ở máy local không cần `TELEGRAM_WEBHOOK_URL`; chỉ đặt khi backend có tên miền công khai.
- **Discord**: tạo bot trong Discord Developer Portal, đặt `DISCORD_BOT_TOKEN`.
  Bật **Message Content Intent** để lệnh `/link` và `/unlink` hoạt động.
- **Ảnh cảnh báo**: Discord và Telegram chỉ tải được ảnh qua URL HTTPS công khai.
  Đặt `S3_PUBLIC_ENDPOINT` trỏ tới endpoint mà hai dịch vụ này truy cập được; để trống
  thì phần chữ vẫn gửi được và ảnh sẽ bị bỏ qua (có log cảnh báo).

Sau khi backend chạy, kiểm tra một kênh bằng endpoint test:

```bash
curl -X POST "http://localhost:8080/api/v1/notification/test-alert?message=test&imageUrl=https%3A%2F%2Fexample.com%2Fa.jpg&channel=all" \
  -H "Authorization: Bearer <token>"
```

`channel` nhận `telegram`, `discord` hoặc `all` (mặc định).

---

## 📌 Hiện trạng và hướng phát triển

Hệ thống đã có các luồng xử lý cảm biến, điều khiển có ACK, camera AI, lịch sử ảnh và Discord. Mức độ ổn định phần cứng, độ chính xác AI và độ trễ cần được đánh giá qua thử nghiệm thực tế.

Một số giới hạn hiện tại:

- Nhiều luồng còn giới hạn nhà yến và khu vực `1/1`.
- Giá trị khí là **ADC thô**, chưa phải CO₂ ppm đã hiệu chuẩn.
- Ngưỡng tự động nằm trong firmware; chưa sử dụng PID.
- ACK chưa xác nhận hoạt động vật lý của tải.
- Chưa hoàn thiện xử lý âm thanh và ứng dụng mobile.

**Hướng phát triển:** quản lý nhiều nhà yến, cấu hình ngưỡng tập trung, bổ sung phản hồi phần cứng, phân tích âm thanh và hoàn thiện đánh giá thực nghiệm.

<div align="center">

**SwiftletCare — Kết nối dữ liệu, tự động hóa môi trường và hỗ trợ giám sát nhà yến.**

</div>
