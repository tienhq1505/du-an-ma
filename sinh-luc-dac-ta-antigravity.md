# Sinh Lực: đặc tả và lộ trình

## 1. Mục tiêu
App nhắc việc đúng giờ và theo dõi tiến độ, ưu tiên sức khoẻ (trước hết là giấc ngủ). Một người dùng, cá nhân. Làm điện thoại Android trước, sau đó đến laptop và PC Windows, dữ liệu đồng bộ giữa các máy. Mất mạng vẫn dùng được. Về sau mở rộng dần thành app all-in-one.

## 2. Quy tắc cho AI viết code
- Đọc hết tài liệu, trình kế hoạch cho tôi duyệt rồi mới code.
- Mỗi lần chỉ làm một giai đoạn. Xong thì dừng để tôi dùng thử.
- Không tự thêm tính năng ngoài tài liệu.
- Mỗi giai đoạn phải build được APK và nêu cách kiểm tra.

## 3. Công nghệ
| Phần | Chọn |
|---|---|
| Ngôn ngữ, giao diện | Kotlin, Compose Multiplatform, Material 3 |
| Kiến trúc | Kotlin Multiplatform: phần chung (dữ liệu, logic, giao diện), phần riêng Android và Windows; MVVM, Repository |
| Dữ liệu | Room (việc, lịch sử), DataStore (cài đặt) |
| Nhắc đúng giờ | AlarmManager (báo thức chính xác), BroadcastReceiver |
| Sao lưu | Xuất/nhập file JSON |
| Đồng bộ (giai đoạn 2) | Supabase: đăng nhập, Postgres, chỉ chủ tài khoản đọc ghi được (Row Level Security) |
| Phiên bản tối thiểu | Android 9 (API 28) |

Lưu ý Android: xin quyền thông báo (Android 13 trở lên) và quyền báo thức chính xác; đặt lại lịch sau khi khởi động máy; hướng dẫn tắt tối ưu pin cho app. Dùng một khoá ký cố định, không đưa lên Git.

## 4. Dữ liệu
- `Task`: id, tên, nhóm (sức khoẻ, cá nhân, công việc), giờ nhắc, các ngày lặp, đang bật, thứ tự.
- `TaskLog`: taskId, ngày, đã xong, thời điểm tích. Mỗi cặp taskId và ngày chỉ có một dòng.
- Số ngày tốt và chuỗi được tính từ `TaskLog`, không lưu sẵn.
- Đổi tên hay tắt một việc không làm mất lịch sử. Thêm việc mới không làm đổi điểm của ngày cũ.

Chuẩn bị cho đồng bộ ngay từ giai đoạn 1: id là UUID; mỗi dòng có `updatedAt`; xoá bằng đánh dấu `deletedAt`; `TaskLog` không trùng theo (taskId, ngày). Máy ghi vào cơ sở dữ liệu cục bộ trước, đồng bộ sau; khi xung đột, bản sửa mới hơn thắng.

## 5. Nội dung mặc định
| Việc | Giờ nhắc |
|---|---|
| Dậy trước 06:30 | 06:00 |
| Đi bộ 10 phút sau ăn tối | 18:35 |
| Tắt máy tính lúc 23:00 | 22:45 |
| Lên giường trước 23:30 | 23:15 |

Giờ nào cũng chỉnh được. Ngày tốt: xong từ 3/4 việc (khi số việc thay đổi thì từ 75%). Mục tiêu 5 ngày tốt mỗi tuần.

## 6. Lộ trình

### Giai đoạn 0: thử thông báo
Một nút đặt nhắc sau vài phút. Đạt khi: thông báo vẫn đến lúc tắt màn hình, đã đóng app, và sau khi khởi động lại máy.

### Giai đoạn 1: bản dùng được
- Màn Hôm nay: danh sách việc, ô tích.
- Màn Lịch: mỗi ngày tô theo tỉ lệ hoàn thành, chạm để tích bù.
- Thông báo có nút **Xong** và **Hoãn 15 phút** (tối đa 2 lần). Đã xong thì không nhắc nữa.
- Sửa việc, giờ nhắc; sao lưu.
- Nhập dữ liệu từ bản web. Định dạng: `{"names":[4 tên], "days":{"YYYY-MM-DD":[4 giá trị true/false]}}`.

Đạt khi: tôi dùng 2 tuần mà không mất dữ liệu, không lỡ thông báo.

### Giai đoạn 2: đồng bộ và bản Windows
- Đăng nhập, đồng bộ việc và lịch sử.
- App Windows cho laptop và PC: màn Hôm nay, Lịch, sửa việc. Thông báo vẫn do điện thoại lo.

Đạt khi: tích lúc mất mạng trên hai máy, có mạng lại thì dữ liệu khớp, không trùng, không mất.

### Giai đoạn 3: tập luyện
- Đồng hồ đếm hiệp. Lịch T2/4/6 sau đi bộ tối: goblet squat, chống đẩy, chèo tạ một tay, Romanian deadlift, dead bug (tạ 10 kg), bắt đầu 2 vòng.
- Cân nặng và vòng bụng hằng tuần, có biểu đồ.
- Widget màn hình chính (Glance).

### Giai đoạn 4: tự động hoá
- Đọc giấc ngủ, bước chân qua Health Connect (dữ liệu từ Mi Fitness). Kiểm tra dữ liệu thật trước, luôn có đường nhập tay.
- Tự tích việc liên quan giấc ngủ, cho phép sửa lại.
- Tổng kết tuần tối Chủ nhật.

## 7. Phát triển về sau (all-in-one)
Chỉ làm khi giai đoạn trước đã dùng đều.

| Mô-đun | Nội dung | Điều kiện cần |
|---|---|---|
| Công việc cá nhân | Hạn chót, nhắc trong giờ làm (07:00–11:30, 13:30–17:00) | Dùng lại `Task`, thêm trường hạn |
| Mục tiêu | Mục tiêu tháng, năm gắn với việc hằng ngày | Đủ lịch sử |
| Tài chính | Ghi chi tiêu, mục tiêu tích luỹ | Thêm khoá app |
| Ghi chú | Nhìn lại cuối tuần | Không |

Chưa làm: giao việc cho nhóm (cần máy chủ, tài khoản, phân quyền; tiếp tục dùng công cụ nhóm riêng).

## 8. Câu lệnh đầu tiên
> Đọc file này. Chưa viết code. Tóm tắt lại bạn hiểu gì, nêu chỗ còn thiếu hoặc rủi ro, rồi đề xuất cấu trúc dự án và các bước cho Giai đoạn 0.
