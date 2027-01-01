# Sinh Lực

Ứng dụng Android (Kotlin Multiplatform + Compose Multiplatform + Material 3) nhắc việc đúng giờ và theo dõi tiến độ hằng ngày, ưu tiên sức khoẻ (trước hết là giấc ngủ).

- **Package / applicationId:** `com.sinhluc.app`
- **minSdk / compileSdk / targetSdk:** `28` / `35` / `35`
- **Đặc tả:** [sinh-luc-dac-ta-antigravity.md](sinh-luc-dac-ta-antigravity.md)
- **Bản mới nhất khuyên cài:** `releases/06-v6-giai-doan-1-v1.0.0/sinhluc-giai-doan-1-v6.apk`

---

## Cấu trúc thư mục

```text
D:\sinh-luc\
├── composeApp\                       # Mã nguồn Kotlin Multiplatform (commonMain, androidMain, commonTest)
├── gradle\                           # Gradle Wrapper & libs.versions.toml
├── keystore\                         # Khóa ký cố định (KHÔNG đưa lên Git — cần tự sao lưu riêng)
├── releases\                         # Tất cả các bản APK đã đánh số theo phiên bản
│   ├── 02-v2-giai-doan-0-final\      # Bản chốt Giai đoạn 0
│   ├── 04-v4-giai-doan-1-buoc-4\     # Bản chốt kiểm tra thực tế Bước 4
│   ├── 05-v5-giai-doan-1-buoc-5\     # Bản bổ sung màn Lịch
│   └── 06-v6-giai-doan-1-v1.0.0\     # Bản hoàn chỉnh Giai đoạn 1 (mới nhất)
├── sinh-luc-dac-ta-antigravity.md    # Tài liệu đặc tả
└── README.md                         # Hướng dẫn & lịch sử nâng cấp các phiên bản
```

> **Lưu ý:** Toàn bộ file `*.apk`, `keystore/`, `local.properties` và file sao lưu `*.json` đều bị chặn bởi `.gitignore` và **không** được đưa lên Git.

---

## Lịch sử phiên bản (đánh số theo thứ tự nâng cấp)

Tất cả các bản APK từ `v1` đến `v6` đều ký bằng **cùng một khóa ký cố định** (`SHA-256: 4eff736693633309707bc2be6044ab015b1ff0fc14f1adbf38d1c6ab77d3e0ea`), nên có thể **cài đè nâng cấp trực tiếp** mà không mất dữ liệu.

| STT / Thư mục | Phiên bản (`versionCode` / `versionName`) | Trạng thái APK | Commit chính |
|---|---|---|---|
| **01** *(đã xóa)* | `1` / `0.1.0-phase0` | Đã xóa (thay bởi **02**) | `0b7b1f8` |
| **02** `releases/02-v2-giai-doan-0-final/` | `2` / `0.1.1-phase0` | Đang giữ | `b81f899` |
| **03** *(đã xóa)* | `3` / `0.2.0-phase1-b4` | Đã xóa (thay bởi **04**) | `3014cb3` → `fb7bd87` |
| **04** `releases/04-v4-giai-doan-1-buoc-4/` | `4` / `0.2.1-phase1-b4` | Đang giữ | `3a7acaf` |
| **05** `releases/05-v5-giai-doan-1-buoc-5/` | `5` / `0.3.0-phase1-b5` | Đang giữ | `f083cb1` |
| **06** `releases/06-v6-giai-doan-1-v1.0.0/` | `6` / `1.0.0` | **Đang giữ (mới nhất)** | `4399def` |

### Chi tiết nâng cấp & loại bỏ từng phiên bản

#### 01 — `v1` (`0.1.0-phase0`) *(đã xóa APK trung gian)*
- **Thêm mới:**
  - Khởi tạo dự án Kotlin Multiplatform (`composeApp`, `androidTarget()`).
  - Báo thức chính xác bằng `AlarmManager.setAlarmClock`, hỗ trợ Direct Boot (`directBootAware="true"`, `device-protected storage`).
  - Xin quyền thông báo (API 33+), báo thức chính xác (API 31–32), tắt tối ưu pin và hướng dẫn Autostart theo dòng máy.
  - Màn hình thử đặt nhắc `1 / 3 / 5` phút hoặc nhập số phút, nút Hủy.
- **Loại bỏ khi lên 02:** Đã xóa file `sinhluc-giai-doan-0.apk` cũ để tiết kiệm dung lượng vì bản `02` sửa lỗi trực tiếp trên Giai đoạn 0.

#### 02 — `v2` (`0.1.1-phase0`) — `releases/02-v2-giai-doan-0-final/`
- **Nâng cấp / sửa lỗi:**
  - Gọi `rescheduleOrCatchUp()` ngay đầu `MainActivity.onResume` trước khi làm mới giao diện.
  - Kiểm tra cả trường hợp thiếu quyền thông báo, tắt thông báo app hoặc tắt kênh thông báo; lưu **lần nhắc bị lỡ** vào `device-protected storage` và hiện thẻ cảnh báo đỏ trên màn hình.
- **Loại bỏ:** Không loại bỏ tính năng nào của Giai đoạn 0.

#### 03 — `v3` (`0.2.0-phase1-b4`) *(đã xóa APK trung gian)*
- **Nâng cấp / thêm mới (Giai đoạn 1 — Bước 1 đến Bước 4):**
  - Thêm tầng dữ liệu Room KMP (`tasks`, `task_logs`, `materialized_days`), DataStore, seed 4 việc mặc định, thuật toán chốt `TaskLog` và tính **Ngày tốt / Chuỗi ngày** (`3014cb3`).
  - Mở rộng báo thức Direct Boot cho nhiều việc: mỗi việc có `requestCode` và `notificationId` riêng, tự đặt lịch ngày lặp kế tiếp ngay khi chuông kêu (`fad2d9b`).
  - Thêm `NotificationActionReceiver` với nút **Xong** và **Hoãn 15 phút** (tối đa 2 lần, `requestCode` riêng cho lịch hoãn, hỗ trợ qua nửa đêm và Direct Boot) (`ba2abd2`).
  - Xây dựng màn **Hôm nay** (ô tích, tiến độ ngày/tuần/chuỗi), màn **Việc** (thêm, sửa, bật/tắt, đổi thứ tự, xóa mềm) và màn **Hệ thống** (`fb7bd87`).
- **Loại bỏ:**
  - **Bỏ màn thử nhắc 1/3/5 phút (`Phase0Screen.kt`)** và cơ chế 1 báo thức đơn lẻ của Giai đoạn 0 (chuyển sang báo thức riêng cho từng đầu việc).
  - Đã xóa file `sinhluc-giai-doan-1-buoc-4.apk` cũ vì bản `04` sửa lỗi mất hàng đợi `pendingLockedCompletions`.

#### 04 — `v4` (`0.2.1-phase1-b4`) — `releases/04-v4-giai-doan-1-buoc-4/`
- **Nâng cấp / sửa lỗi:**
  - Sửa lỗi `pendingLockedCompletions` bị xóa trước khi ghi vào Room: chuyển sang **đọc snapshot → ghi Room thành công → chỉ xóa đúng các mục đã ghi** (giữ nguyên mục lỗi và mục mới thêm đồng thời).
  - Bổ sung unit test `PendingCompletionFlushTest`.
- **Loại bỏ:** Hàm xóa toàn bộ hàng đợi cũ `drainPendingLockedCompletions()`.

#### 05 — `v5` (`0.3.0-phase1-b5`) — `releases/05-v5-giai-doan-1-buoc-5/`
- **Nâng cấp / thêm mới (Giai đoạn 1 — Bước 5):**
  - Thêm tab **Lịch** theo tháng (tuần bắt đầu từ Thứ Hai, chuyển tháng/năm), tô màu đủ 5 trạng thái (`>= 75%`, `< 75%`, `0%`, `Ngày nghỉ`, `Chưa có dữ liệu / Tương lai`), đánh dấu viền đậm cho Hôm nay và chú thích màu.
  - Hiện tổng ngày tốt, chuỗi hiện tại, tuần này `X/5`.
  - Chạm ngày trong khoảng `trackingStartDate..today` để xem việc và tích bù / bỏ tích; sửa ngày cũ không đụng tới lịch nhắc.
  - Dùng lại 100% `ProgressCalculator` và `SinhLucRepository`.
  - Bổ sung unit test `CalendarStep5Test`.
- **Loại bỏ:** Không loại bỏ tính năng nào.

#### 06 — `v6` (`1.0.0`) — `releases/06-v6-giai-doan-1-v1.0.0/` *(mới nhất)*
- **Nâng cấp / thêm mới (Giai đoạn 1 — Bước 6, hoàn tất Giai đoạn 1):**
  - Thêm tab **Sao lưu**: xuất/khôi phục file sao lưu JSON toàn bộ và nhập dữ liệu từ bản web `{"names":[4 tên], "days":{"YYYY-MM-DD":[4 giá trị true/false]}}`.
  - Kiểm tra nghiêm ngặt toàn bộ file JSON trước khi ghi (file lỗi không thay đổi dữ liệu).
  - Hiện hộp thoại **Xem trước & Xác nhận** (kết quả khớp 4 tên việc, khoảng ngày, số ngày khuyết tự điền `0` việc xong, số ngày trùng ghi đè).
  - Tự sao lưu dữ liệu hiện tại vào `filesDir/auto_backups` trước mỗi lần nhập / khôi phục, thực thi ghi toàn bộ trong một transaction duy nhất.
  - Cập nhật `.gitignore` chặn file sao lưu `*.json`.
  - Bổ sung unit test `BackupAndWebImportStep6Test`.
- **Loại bỏ:** Không loại bỏ tính năng nào.
