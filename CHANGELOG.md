# Lịch sử thay đổi

Định dạng theo [Keep a Changelog](https://keepachangelog.com/vi/1.1.0/).

## [1.8] – 2026-12-03

Tính năng thông minh — mỗi cái có công tắc riêng trong *Dynamic → Thông báo trên đảo*, không dùng thì tắt là không hiện.

### Thêm
- **⏰ Báo thức sắp reo** (mặc định bật): giờ báo thức trong 12 giờ tới hiện nhỏ ở góc phải lúc đảo rảnh.
- **↓ Tốc độ mạng**: hiện tốc độ tải ở góc phải khi đang tải nặng (> 300 KB/s); chỉ đo khi màn hình sáng.
- **📞 Cuộc gọi**: đổ chuông → "Cuộc gọi đến"; đang gọi → đếm giờ; chạm đảo để về màn hình cuộc gọi. Cần quyền trạng thái điện thoại (không đọc số).
- **📅 Lịch hẹn**: nhắc cuộc hẹn còn 15 phút, 5 phút và lúc bắt đầu. Cần quyền đọc lịch.
- **🧭 Dẫn đường Google Maps**: mũi tên rẽ + khoảng cách + đường trên đảo, chạm để mở Maps. Chỉ đọc thông báo của Google Maps.
- **⌂ Điều khiển đèn trong bảng đảo** (trang "Nhà"): đèn chia theo phòng, chạm để bật / tắt; đổi màu khi ESP xác nhận, quá 4 s báo "Không phản hồi". Cần tài khoản MQTT điều khiển riêng (mặc định tên `island-ctl`; tài khoản "island" vẫn chỉ đọc). Lệnh xếp hàng cách nhau ≥ 125 ms để không vượt giới hạn 10 tin/giây của EMQX miễn phí.

## [1.7] – 2026-12-03

### Sửa
- **App thỉnh thoảng crash** (StackOverflowError khi vuốt trang trong bảng đảo): trang Nhắc nhở tự dựng lại theo bộ đếm nhịp; khi mở lại trang, bộ đếm chưa đổi → dựng lại vô tận → tràn ngăn xếp. Nay cập nhật theo đồng hồ thật (10 s) và chặn dựng lại lồng nhau cho mọi trang. Thêm ghi nguyên nhân crash vào `files/crash.txt` để lần sau dễ tìm.
- **Dòng karaoke trên đảo vẫn hiện khi tạm dừng nhạc**: nay tạm dừng thì dòng lời thu lại (đảo nhạc vẫn giữ khi app nhạc chạy ngầm).
- **Khay kéo ảnh chạy quá nhanh, không chọn được app ở mép**: vùng mép 64 → 34 dp (trước phủ gần hết ô app đầu/cuối), phải giữ ở mép 0,35 s mới cuộn, cuộn bắt đầu chậm (tối đa 640 dp/s thay vì ~2700 px/s), ngừng cuộn thì ô app tự nằm gọn, app đang chọn "hút" thêm 14 dp mỗi bên.

### Thêm
- **Tự tắt Trợ năng khi mở app ngân hàng**: chọn sẵn các app ngân hàng / ví phổ biến có trong máy (MB Bank, ZaloPay…), thêm / bỏ trong *Trợ năng → Ứng dụng ngân hàng*. Mở app → tạm tắt 5 phút, đảo báo; hết 5 phút mà vẫn ở app ngân hàng thì tắt tiếp.
- **Sắp xếp / ẩn trang bảng đảo**: *Dynamic → Bảng đảo*, kéo ≡ để đổi thứ tự, công tắc để ẩn.
- **Chạm ảnh bìa / cột sóng trên đảo** (hoặc đĩa than / tên bài trong bảng) → mở app nhạc.
- **Chế độ hiệu năng** (*Dynamic → Hiệu năng*): Tiết kiệm pin (đảo gần như ngủ khi rảnh, ~3 khung/giây), Cân bằng (60 khung/giây khi có chuyển động — mặc định), Mượt nhất (120).
- **Thông báo nhà thông minh (HomeGlass)** qua MQTT (TLS, tài khoản chỉ đọc, kênh `hg/notify`): info 4 s (xếp hàng sau nhạc / hẹn giờ), warn 10 s + rung (chen lên nhạc, chờ hẹn giờ), **báo động** đè lên nhạc — chữ đỏ, quầng đỏ nhấp nháy, rung lặp tới khi chạm tắt (tối đa 60 s). Biểu tượng theo loại (📡 ✅ 🌡️ ⚠️ ⬆️ 💡 🚪 🔔 🔥 💧 🏠). Cài đặt trong *Trợ năng → Nhà thông minh*.
- **Đồng bộ với Atoll trên Windows qua GitHub** (kho riêng tư, fine-grained token): ghi chú, nhắc nhở, chủ đề / ánh sáng / nhân vật; bộ nhớ tạm tuỳ chọn. Gộp từng mục, xoá giữ "bia mộ" 30 ngày. Cài đặt trong *Trợ năng → Đồng bộ GitHub*.

- **Thông báo trên đảo** (chuyển từ Atoll, không cần quyền mới): đèn báo camera (chấm xanh) / micro (chấm cam) khi app khác đang dùng, tai nghe vừa kết nối, đổi chế độ chuông, pin còn 20 % / 10 %, sạc đầy. Bật / tắt từng mục trong *Dynamic → Thông báo trên đảo*.

### Thay đổi
- Mục Trợ năng của app cài đặt không còn dựng lại mỗi lần quay lại app (không mất chữ đang gõ dở).
- Lời bài hát: lỗi mạng / bị giới hạn tần suất không còn bị nhớ thành "không có lời" tới khi tắt app (thử lại ở lần nhạc đổi trạng thái sau); gộp truy vấn trùng; gỡ log chẩn đoán.

## [1.6] – 2026-11-26

Bảng mở rộng của đảo làm lại theo Atoll: **8 trang vuốt ngang**.

### Thêm
- **Khung bảng mới**: tên trang · chấm trang (giãn lò xo) · đồng hồ; vuốt ngang đổi trang (kéo theo tay, mép đầu/cuối nặng tay), hiệu ứng Reveal, chiều cao co giãn hơi nảy theo trang. Màu nền theo chủ đề.
- **Nhạc**: đĩa than quay (1 vòng/15 s) có ảnh bìa, thanh tua dẻo như thạch, nút phát tròn trắng, thanh âm lượng, 24 cột sóng theo màu ảnh bìa, **khung lời bài hát karaoke** (dòng trước / đang hát / sau, phần đã hát sáng dần).
- **Karaoke trên viên đảo**: đảo cao thêm một dòng, chữ nảy lên khi sang câu mới, phần đã hát sáng dần, bề ngang co giãn theo câu. Lời lấy từ LRCLIB (tự làm sạch tên bài, đoán ca sĩ trong ngoặc vuông, bộ nhớ đệm 24 bài).
- **Thời tiết** (Open-Meteo, theo thành phố bạn gõ): nhiệt độ, 12 giờ tới, 8 chỉ số (độ ẩm, gió, hướng, UV, cảm giác, mưa, mọc, lặn), 7 ngày có dải nhiệt độ.
- **Hẹn giờ / Pomodoro / Bấm giờ**: vòng 132 dp; Pomodoro 25 · 5 · 15 phút × 4 phiên, tự chuyển phiên; bấm giờ hiện trên đảo.
- **Ghi chú** nhanh (Enter để lưu, chạm để chép, ✕ để xoá).
- **Bộ nhớ tạm**: lịch sử 30 mục chữ đã sao chép, chạm để chép lại; bỏ qua mật khẩu/OTP.
- **Nhắc nhở** gõ tự nhiên: "họp 15:00", "mai 9h gọi mẹ", "30 phút nữa uống nước", "25/12 8:30"… Tới giờ: đảo hiện chuông + tên việc, rung, thông báo.
- **Hệ thống**: pin (%, nhiệt độ, đang sạc), RAM, bộ nhớ trống, thời gian bật máy.
- Cài đặt mới: *Dynamic → Nhạc & lời bài hát* (bật/tắt tìm lời, hiện lời trên đảo).

### Thay đổi
- **Bỏ đồng hồ trên viên đảo** (thanh trạng thái đã có giờ); đảo rảnh / đảo nhạc gọn hơn 28 dp.
- **Bỏ thanh âm lượng** trong trang Nhạc.
- Quyền **Internet** (chỉ cho lời bài hát + thời tiết — xem [PRIVACY.md](PRIVACY.md)) và **báo thức chính xác** (nhắc nhở đúng giờ).

### Sửa
- **Nhân vật bơi/quay/vẫy loạn xạ khi có nhạc** (cá, hành tinh, robot, slime, nhịp tim, khủng long, ngôi sao, bạch tuộc, dơi, mặt trăng, mặt trời): chuyển động dùng pha cộng dồn thay vì sin(t × tốc độ) — tốc độ đổi theo nhịp mà không nhảy vọt. Cá quay đầu mềm thay vì lật tức thì.
- **Chuyển trang bảng đảo bị giật**: không đổi cỡ cửa sổ mỗi khung hình nữa (co giãn bằng outline trên GPU), hiệu ứng Reveal qua lớp GPU, giữ lại trang đã dựng và dựng sẵn trang kế bên lúc rảnh, viên đảo bên dưới ngừng vẽ khi bị bảng che. Khung chậm nhất (1%) 150 ms → 23 ms.
- **App cài đặt giật khi chọn chủ đề / ánh sáng / nhân vật**: chỉ đổi viền & màu chữ thay vì dựng lại cả trang; chuyển mục không còn làm mờ cả khung dài.
- Khung lời trong trang Nhạc: phần đã hát nay sáng dần đúng (trước bị xám cả dòng).
- Lời bài hát: tên trong ngoặc vuông ("… [Tama] [Cukak Remix]") được dùng làm ca sĩ dự phòng; nới thời lượng ±8 s khi tên bài khớp.
- Đồng hồ trên đảo chỉ tạo chuỗi mới khi sang phút (bớt cấp phát mỗi khung hình); bóng đổ 9-patch co giãn cả chiều dọc.

## [1.5] – 2026-11-26

App cài đặt làm lại kiểu kính (glass), thêm toàn bộ hiệu ứng giao diện của Atoll.

### Thêm
- **App chia 2 mục** "✦ Dynamic" và "♿ Trợ năng", có viên đảo xem trước chạy trực tiếp ở trên, chuyển mục bằng hiệu ứng trượt Reveal của Atoll, các thẻ hiện so le.
- **19 chủ đề** đúng bảng màu Atoll: Liquid glass, See-through, Matte; 4 mùa Xuân/Hạ/Thu/Đông có cảnh động (cánh hoa, sóng biển, lá rơi, tuyết + ánh nến); Midnight, Graphite, Ocean, Forest, Sunset, Rose, Lavender, Neon; chủ đề sáng Snow, Sand, Mint, Sky.
- **Ánh sáng khi rảnh**: Không / Aurora / Sunset / Ocean / Neon / Frost.
- **Hoạt ảnh**: nảy lò xo, tốc độ Thường/Nhanh, phản hồi theo nhạc, **sóng lỏng** (viền gợn khi chạm / đổi bài / đổi chủ đề, gợn loang khi chạm), sóng theo nhạc, độ mạnh sóng 10–100%.
- **Kích thước**: thanh chỉnh độ rộng đảo, bật/tắt bóng đổ.

### Sửa
- Đảo mặc định **hẹp hơn 16 dp**.
- App bị buộc dừng (HiOS dọn đa nhiệm) làm Android xoá Trợ năng → nay tự bật lại khi app chạy lại (nếu bạn không tự tắt).
- Đóng app cài đặt thì giải phóng giao diện, không giữ bộ nhớ đồ hoạ.
- **Cảnh 4 mùa (tuyết, lá, hoa, sóng) hết giật**: cập nhật mỗi khung hình theo thời gian thật thay vì 15 fps; nhịp khung hình lúc rảnh khớp màn 120 Hz.
- **Bộ nhớ đồ hoạ không còn phình** (trước có thể lên ~460 MB): bóng đổ dựng sẵn thành ảnh 9-patch thay vì làm mờ lại mỗi khung hình; nay ổn định ~45–50 MB.

## [1.4] – 2026-11-26

Viên đảo luôn hiện được làm lại **theo đúng mã nguồn Atoll** (Dynamic Island cho Windows, MIT — xem [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)).

### Thêm
- **38 nhân vật** trong viên thuốc (Đôi mắt mặc định, Mèo, Ma, Robot, Cá, Hành tinh, Slime, Nhịp tim, Thỏ, Cú mèo, Khủng long, Ngôi sao, Mây, Claude, Cua Clawd, Cún, Cáo, Gấu trúc, Gấu, Ếch, Chim cánh cụt, Gà con, Heo, Koala, Chuột, Ong, Bạch tuộc, Nấm, Xương rồng, Người ngoài hành tinh, Dơi, Mặt trăng, Mặt trời, Ngọn lửa, Giọt nước, Trái tim, Bí ngô, Không có). Mỗi nhân vật thở, chớp mắt, đảo mắt, nhún theo nhạc với chuyển động riêng. Chọn trong app: **"Chọn nhân vật trên đảo"**.
- **7 cảm xúc** khi chạm vào nhân vật: yêu, giận, ngạc nhiên, buồn, chóng mặt, cười, đeo kính râm.
- **Aura "Aurora"** (xanh–tím–xanh lơ; nhân vật Claude/Clawd: cam) trượt 1 chu kỳ / 4s, dâng từ mép dưới, thở 0.45↔0.9, viền dưới phát sáng.
- **Bóng đổ** mềm; **đổi bài** thì bóng loé màu ảnh bìa rồi tắt dần trong 1.3s, nhân vật nhảy mừng.
- **Bọng nhạc**: mép dưới phồng một bọng đi lang thang khi phát nhạc; **sóng nhạc** 4 vạch chu kỳ ngẫu nhiên, màu chủ đạo của ảnh bìa.
- **Vòng tiến độ** khi hẹn giờ (chấm xanh, chạy theo chiều kim đồng hồ).
- Lò xo bề ngang 380/24, **nhún khi chạm** (96%, lò xo 520/18), cú "đẩy" mỗi lần đổi trạng thái, **hiện lại mềm** sau khi đóng bảng.

### Đổi
- Viên thuốc tách thành cửa sổ vẽ (không nhận chạm) + cửa sổ cảm ứng vừa khít: bóng và aura không còn chặn kéo thanh thông báo.
- Không tạo đối tượng đồ hoạ mới mỗi khung hình (tiết kiệm RAM); đứng yên vẽ 30 khung hình/giây, chuyển động vẽ đủ tốc độ màn hình.

## [1.3.1] – 2026-11-26

### Sửa
- Đảo không có ảnh bìa với YouTube (YouTube chỉ gửi link ảnh trên Internet, IslandDrop không có quyền Internet). Giờ thử thêm icon trong mô tả bài và link ảnh nội bộ; vẫn không có thì dùng **icon app nhạc** (sóng nhạc và viền sáng lấy màu theo icon).

## [1.3] – 2026-11-26

Đảo luôn hiện kiểu **Atoll**.

### Thêm
- **Hoạt động trực tiếp trên viên đảo** (giãn ra theo lò xo, nội dung hiện dần):
  - **Nhạc**: ảnh bìa + sóng nhạc 4 vạch nhảy, viền sáng "thở" theo màu ảnh bìa.
  - **Hẹn giờ**: đồng hồ + đếm ngược; hết giờ thì hiện "Hết giờ", rung và thông báo.
  - **Sạc pin**: cắm sạc thì hiện tia sét + % pin vài giây.
- **Bảng mở rộng 3 tab** (chạm hoặc vuốt xuống viên đảo): **Nhạc** (ảnh bìa, tên bài, thanh tua kéo được, lùi / phát-dừng / sang bài), **Ứng dụng** (app mở nhanh), **Hẹn giờ** (1–30 phút, +1 phút, Hủy). Nở ra từ viên đảo, tự thu sau 12 giây không chạm.
- **Vuốt ngang viên đảo** để chuyển bài.
- **Tắt Trợ năng 5 phút rồi tự bật lại** (cho app ngân hàng như MB Bank): nút ngay trong thông báo "IslandDrop đang chạy", trong tab Ứng dụng, và ô cài đặt nhanh. Đang tạm tắt thì có nút "Bật lại ngay"; khởi động lại máy vẫn tự bật lại đúng giờ.
- Viên đảo dùng **lớp phủ Trợ năng** (nằm trên thanh trạng thái) nên chạm vào chỗ camera luôn trúng.

### Đổi
- Chạm viên đảo mở bảng 3 tab thay cho khay app nhanh cũ.
- Thông báo thường trực đổi sang mức "thấp" để luôn thấy nút.

## [1.2] – 2026-11-26

### Thêm
- **Ô cài đặt nhanh "Trợ năng đảo"**: chạm để tắt/bật Trợ năng của IslandDrop — dùng khi app ngân hàng (vd MB Bank) yêu cầu tắt Trợ năng trước khi đăng nhập. Cần quyền `WRITE_SECURE_SETTINGS` (cấp qua adb); chưa có quyền thì ô mở trang Trợ năng.
- **Chế độ "Đảo luôn hiện"** (ô cài đặt nhanh + nút trong app): viên đen luôn hiện quanh camera, chạm để mở khay **app mở nhanh**; chạm lại hoặc chạm ra ngoài để thu. Tự ẩn khi xoay ngang.
- Màn hình **chọn app mở nhanh** (nút "+" trên khay mở nhanh, hoặc trong app).
- Nút trong app để thêm 2 ô vào thanh cài đặt nhanh (Android 13+).

### Đổi
- Tắt Trợ năng bằng ô cài đặt nhanh sẽ không bị cơ chế tự bật lại bật ngược lại.

## [1.1] – 2026-11-24

### Sửa
- **Giữ ảnh đang xem / thẻ "Đã sao chép" ngừng chạy sau khi dọn đa nhiệm.** Khi HiOS giết app (vuốt bỏ thẻ app, nút "Dọn dẹp"), Android đánh dấu Trợ năng là *Crashed* và không tự kết nối lại, dù Cài đặt vẫn hiện "đang bật".
  - Ẩn IslandDrop khỏi màn hình đa nhiệm để không vô tình vuốt bỏ.
  - Tự kiểm tra lúc khởi động và mỗi 5 phút; nếu Trợ năng bị ngắt thì hiện **thông báo "Bấm để bật lại"**.
  - Màn hình cài đặt ghi rõ "Bị hệ thống ngắt" thay vì "đang bật".
  - **Tự bật lại Trợ năng** không cần thao tác nếu đã cấp quyền `WRITE_SECURE_SETTINGS` qua máy tính (tùy chọn, xem README).

## [1.0] – 2026-11-24

Bản đầu tiên, thử trên Tecno Camon 30 5G (Android 16, HiOS 16.3).

### Thêm
- Khay kéo thả mọc ra từ chỗ camera: viên gợi ý khi bắt đầu kéo, giãn thành khay khi kéo tới đảo.
- Gửi ảnh, video, tệp sang app khác bằng cách thả lên icon (một hoặc nhiều tệp).
- Kéo **chữ đã bôi đen** lên đảo để gửi văn bản.
- **Giữ ảnh đang xem** trong Thư viện Tecno: ảnh bay lên đảo, khay mở ra để chạm chọn app. Nhận ra ảnh bằng ngày giờ trên màn hình và so màu với ảnh thu nhỏ.
- Thẻ **"Đã sao chép"** khi bấm Sao chép / Copy ở bất kỳ app nào; giữ thẻ rồi kéo tới app hoặc chạm để chọn.
- Nút **"+ Thêm app"**: ghim app lên đầu, ẩn app khỏi khay.
- App hay dùng tự lên đầu khay.
- Tự cuộn khi rê sát mép (có gia tốc, mượt từng phần pixel); vuốt ngang có quán tính ở chế độ chạm.
- Rung nhẹ khi rê qua icon; chuyển động lò xo 120Hz.
- Tự bật lại sau khi khởi động máy hoặc cập nhật app.
- Ghi log ra file `files/log.txt` (không ghi nội dung người dùng).

### An toàn
- Cửa sổ overlay không nhận chạm và độ mờ ≤ 0.8 khi không dùng → không cản thao tác.
- Không yêu cầu quyền Internet. Bỏ qua nội dung bộ nhớ tạm được đánh dấu nhạy cảm.
- Tệp chia sẻ tạm tự xóa sau 24 giờ.
