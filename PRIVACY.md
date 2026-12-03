# Quyền riêng tư

IslandDrop được thiết kế để **mọi thứ nằm trong máy của bạn**.

## Tóm tắt

- **Internet chỉ dùng cho 2 việc, và chỉ gửi đúng những thứ sau** (từ bản 1.6):
  - **Lời bài hát** → `lrclib.net`: tên bài, tên ca sĩ, tên album, thời lượng của bài đang phát. Tắt được trong app: *Dynamic → Nhạc & lời bài hát*.
  - **Thời tiết** → `open-meteo.com`: tên thành phố bạn tự gõ, rồi toạ độ của thành phố đó. **Không dùng định vị của máy.** Không gõ thành phố thì không gửi gì.
  - Không gửi tên máy, tài khoản, mã định danh hay bất kỳ dữ liệu nào khác; không có quảng cáo, không thống kê.
- **Từ bản 1.7, thêm 2 kết nối TÙY CHỌN (mặc định tắt, chỉ chạy khi bạn tự bật và tự nhập tài khoản):**
  - **Thông báo nhà thông minh** → máy chủ MQTT của nhà bạn (địa chỉ do bạn nhập, cổng 8883, mã hoá TLS, có kiểm tra chứng chỉ). App chỉ **nhận** tin ở kênh `hg/notify` bằng tài khoản **chỉ đọc**, không gửi gì lên. Mật khẩu chỉ lưu trong máy (bộ nhớ riêng của app), không ghi vào log.
  - **Đồng bộ với Atoll** → `api.github.com`, vào **kho GitHub riêng tư của chính bạn**: ghi chú, nhắc nhở, chủ đề / ánh sáng / nhân vật; bộ nhớ tạm **chỉ khi** bạn bật thêm. **Dữ liệu trên GitHub không mã hoá** (ai có quyền vào kho đó đọc được). Mã GitHub chỉ lưu trong máy, không ghi vào log.
  - App **không** đọc nội dung thông báo của app khác (kể cả Telegram) — thông báo nhà đi thẳng qua MQTT.
  - **Điều khiển đèn** (tùy chọn, từ 1.8): nếu bạn nhập thêm *tài khoản điều khiển*, app dùng nó để nhận tên + trạng thái đèn (`hg/node/+/config`, `hg/dev/+/+/state`) và **chỉ gửi lệnh bật / tắt khi bạn chạm** (`hg/dev/<đèn>/set`).
- **Tính năng thông minh từ bản 1.8 (đều mặc định TẮT, chỉ chạy khi bạn tự bật):**
  - **Cuộc gọi**: quyền *trạng thái điện thoại* để biết đang đổ chuông / đang gọi và đếm giờ. **Không đọc số gọi đến, danh bạ hay nhật ký cuộc gọi.**
  - **Lịch hẹn**: quyền *đọc lịch*, chỉ đọc **tiêu đề và giờ bắt đầu** của cuộc hẹn trong 16 phút tới để nhắc trên đảo. Không lưu, không gửi đi.
  - **Dẫn đường Google Maps**: đọc **duy nhất** thông báo dẫn đường của Google Maps (khoảng cách, hướng rẽ, mũi tên) để hiện trên đảo. Thông báo của mọi app khác bị bỏ qua ngay khi so tên ứng dụng — không đọc, không lưu.
  - **Tốc độ mạng**: chỉ đọc tổng số byte đã tải của cả máy (không biết app nào, trang nào).
  - **Báo thức sắp reo**: chỉ đọc giờ báo thức kế tiếp do hệ thống cung cấp.
- **Không thu thập, không theo dõi, không quảng cáo.**
- Nội dung chỉ được gửi tới **app bạn tự chọn** (bằng cách thả hoặc chạm vào icon của app đó).

## App đọc gì, khi nào

| Dữ liệu | Khi nào | Lưu ở đâu |
|---|---|---|
| Ảnh / tệp bạn kéo thả | Chỉ khi bạn thả lên một app trong khay | Bản chép tạm trong bộ nhớ đệm của app, **tự xóa sau 24 giờ** |
| Ảnh đang xem trong Thư viện | Chỉ khi bạn giữ ngón tay lên ảnh (cần bật Trợ năng + quyền đọc ảnh) | Ảnh chụp màn hình thu nhỏ chỉ nằm trong bộ nhớ để so màu, không ghi ra file |
| Danh sách ảnh trong máy | Để tìm đúng ảnh đang xem: đọc ảnh thu nhỏ của các ảnh cùng phút chụp hoặc gần đây | Đặc trưng màu giữ tạm trong bộ nhớ, mất khi app tắt |
| Bộ nhớ tạm (clipboard) | **Chỉ ngay sau khi bạn bấm "Sao chép"/"Copy"** | Lịch sử 30 mục gần nhất trong bộ nhớ riêng của app (trang *Bộ nhớ tạm* của đảo, xoá được từng mục hoặc tất cả). Nội dung nhạy cảm (mật khẩu, OTP, dãy 4–8 số) bị bỏ qua |
| Ghi chú, nhắc nhở | Khi bạn gõ trong bảng đảo | Bộ nhớ riêng của app, không gửi đi đâu |
| Sự kiện Trợ năng | Thông báo của Thư viện Tecno, và nút bấm có chữ "Sao chép"/"Copy" | Không lưu nội dung; log chỉ ghi số ký tự hoặc nhãn nút |
| Bài nhạc đang phát *(nếu cho phép Truy cập thông báo)* | Liên tục khi bật Đảo luôn hiện: tên bài, ca sĩ, ảnh bìa, vị trí phát qua MediaSession | Chỉ giữ trong bộ nhớ; **không đọc nội dung thông báo** |
| Thống kê app hay dùng | Khi bạn gửi qua một app | Số lần dùng mỗi app, trong bộ nhớ riêng của IslandDrop |

## Dịch vụ Trợ năng

Dịch vụ Trợ năng của IslandDrop:
- **không** chặn, thay đổi hay giả lập thao tác chạm;
- **không** đọc nội dung các app khác, ngoài: thông báo của Thư viện Tecno, chữ trên màn hình xem ảnh (ngày giờ) khi bạn giữ ảnh, và nhãn của nút vừa bấm;
- chỉ chụp màn hình khi bạn giữ ảnh trong Thư viện, để nhận ra ảnh đang xem.

Nếu bạn cấp thêm quyền tùy chọn `WRITE_SECURE_SETTINGS` (chỉ cấp được qua adb), IslandDrop chỉ dùng nó để tắt/bật lại **đúng dịch vụ Trợ năng của chính nó** khi hệ thống ngắt dịch vụ này; các dịch vụ Trợ năng của app khác được giữ nguyên.

Bạn có thể tắt Trợ năng bất cứ lúc nào trong **Cài đặt → Trợ năng**. Các tính năng kéo thả vẫn chạy bình thường mà không cần Trợ năng.

## Xóa dữ liệu

Gỡ app sẽ xóa toàn bộ dữ liệu của IslandDrop (bản chép tạm, thống kê, cài đặt ghim/ẩn, log).
