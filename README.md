# IslanDrop By Thai_Dat_Dep_Zai :)

> Kéo ảnh, chữ lên **đảo** (chỗ camera) rồi thả vào app để gửi — giống "Origin Island" của Vivo, làm cho máy Android khác.

IslandDrop là một app Android nhỏ, viết bằng Java, **không cần root**, không sửa hệ thống. Nó vẽ một khay màu đen mọc ra từ chỗ camera đục lỗ, nhìn như đảo (Dynamic Island) giãn ra, để bạn chia sẻ nội dung sang app khác chỉ bằng một cú kéo.

Được làm và thử trên **Tecno Camon 30 5G (CL6), Android 16, HiOS 16.3, màn hình 120Hz**.

---

## ✨ Tính năng

| Tính năng | Cách dùng |
|---|---|
| **Kéo ảnh lên đảo** | Ở lưới ảnh trong Thư viện, giữ một ảnh (hoặc chọn nhiều ảnh) rồi kéo lên chỗ camera. Khay giãn ra với các app; rê tới app nào thì icon phóng to và máy rung nhẹ; thả để gửi. |
| **Kéo chữ lên đảo** | Bôi đen một đoạn chữ ở bất kỳ app nào, giữ lên phần bôi đen rồi kéo lên đảo. |
| **Giữ ảnh đang xem** *(Thư viện Tecno)* | Mở một ảnh, giữ ngón tay lên ảnh: ảnh thu nhỏ **bay lên đảo**, khay mở ra để chạm chọn app. |
| **Thẻ "Đã sao chép"** | Bấm **Sao chép / Copy** ở bất kỳ app nào: đảo hiện thẻ xem trước. Giữ thẻ rồi kéo tới app, hoặc chạm thẻ rồi chạm app. |
| **Nút "+" thêm app** | Ô cuối khay. Mở danh sách mọi app nhận chia sẻ: **Ghim lên đầu / Bình thường / Ẩn**. App cài sau này tự có trong danh sách. |
| **38 nhân vật trên đảo** | Đôi mắt, mèo, ma, robot, cá, thỏ, cú, khủng long, cún, cáo, gấu trúc, ếch, chim cánh cụt, bạch tuộc, Claude, cua Clawd… Mỗi nhân vật thở, chớp mắt, nhún theo nhạc; **chạm vào nhân vật** để xem 7 cảm xúc. Chọn trong app. |
| **Đảo luôn hiện kiểu Atoll** | Bật bằng ô cài đặt nhanh *Đảo luôn hiện*. Viên đảo hiện **hoạt động trực tiếp**: ảnh bìa + sóng nhạc khi phát nhạc (**chạm ảnh bìa** để mở app nhạc), **lời karaoke** ngay trên đảo, đếm ngược hẹn giờ / Pomodoro / bấm giờ, % pin khi cắm sạc, nhắc nhở. Vuốt ngang để chuyển bài. Tự ẩn khi xoay ngang. |
| **Bảng đảo 8 trang** | **Chạm / vuốt xuống** viên đảo: Nhạc (đĩa than, tua, lời bài hát), Thời tiết, Hẹn giờ / Pomodoro / Bấm giờ, Ghi chú, Bộ nhớ tạm (30 mục), Nhắc nhở (gõ "họp 15:00", "mai 9h"…), Ứng dụng, Hệ thống. Vuốt ngang đổi trang; **kéo để sắp xếp / ẩn trang** trong app. |
| **19 chủ đề, 4 mùa** | Liquid glass, See-through, Matte, Xuân / Hạ / Thu / Đông có cảnh động, Midnight, Neon… + ánh sáng khi rảnh, sóng lỏng, nảy lò xo. App cài đặt kiểu kính 2 mục *Dynamic* / *Trợ năng*. |
| **Thông báo trên đảo** | Đèn báo camera (chấm xanh) / micro (chấm cam), tai nghe vừa kết nối, đổi chế độ chuông, pin yếu / sạc đầy. |
| **Nhà thông minh** *(tùy chọn)* | Nhận thông báo từ HomeGlass qua MQTT (TLS, tài khoản chỉ đọc): báo động đè lên nhạc, rung tới khi chạm tắt. |
| **Đồng bộ với Atoll** *(tùy chọn)* | Ghi chú, nhắc nhở, chủ đề dùng chung với Atoll trên Windows qua kho GitHub riêng tư của bạn. |
| **Chế độ hiệu năng** | Tiết kiệm pin / Cân bằng / Mượt nhất. |
| **App ngân hàng** | Mở app ngân hàng trong danh sách (vd MB Bank) là **tự tạm tắt Trợ năng 5 phút** rồi tự bật lại. Hoặc bấm tay **"Tắt Trợ năng 5 phút"** trong thông báo *IslandDrop đang chạy*. |
| **Tự cuộn mượt** | Khay nhiều app: giữ ở sát mép trái/phải một chút để tự cuộn (bắt đầu chậm, dễ dừng đúng app), hoặc vuốt ngang khi ở chế độ chạm. |
| **Hiệu ứng lò xo 120Hz** | Mọi chuyển động dùng lò xo vật lý, nảy nhẹ giống Vivo. |
| **Thông minh dần** | App bạn hay gửi tự lên đầu khay. |

Khi không kéo gì, cửa sổ của app **vô hình và không cản chạm** (độ mờ ≤ 0.8 nên Android cho chạm xuyên qua).

---

## 📱 Yêu cầu

- Android **10 trở lên** (minSdk 29). Đã thử trên Android 16.
- Máy có camera đục lỗ ở giữa mép trên sẽ đẹp nhất.
- Tính năng **giữ ảnh đang xem** hiện chỉ hỗ trợ **Thư viện HiOS (`com.gallery20`) bản tiếng Việt** trên Tecno / Infinix / itel. Các tính năng còn lại chạy trên đa số máy Android.

---

## 📥 Cài đặt

1. Tải file `.apk` ở mục **Releases** (hoặc tự build — xem bên dưới).
2. Mở file trên điện thoại, cho phép **"Cài ứng dụng không rõ nguồn gốc"**.
3. Mở app **IslandDrop** và bấm lần lượt:
   - **Cấp quyền hiển thị trên ứng dụng khác** — bắt buộc, để vẽ khay.
   - **Cho phép thông báo** — không bắt buộc.
   - **Cho chạy nền** — nên bật, để máy không tắt app khi tiết kiệm pin.
   - **Giữ ảnh đang xem: cho phép đọc ảnh** và **bật Trợ năng** — chỉ cần nếu dùng tính năng giữ ảnh / thẻ "Đã sao chép".
   - **BẬT khay kéo thả**.
4. Trên Xiaomi / Oppo / Vivo / Tecno: vào cài đặt pin của máy, bật **Tự khởi động** cho IslandDrop.
5. **Đừng dùng nút "Dọn dẹp" để tắt IslandDrop.** Khi hệ thống giết app, Trợ năng bị ngắt và Android không tự bật lại. App sẽ hiện thông báo **"Bấm để bật lại"** — bấm vào, tắt rồi bật lại *IslandDrop: giữ ảnh để gửi*.

### App ngân hàng báo "tắt Trợ năng"

Một số app ngân hàng (vd **MB Bank**) không cho đăng nhập khi có dịch vụ Trợ năng lạ đang bật. Đây là cơ chế bảo vệ tài khoản của ngân hàng — IslandDrop **không** tìm cách né nó. Thay vào đó:

1. **Tự động:** app trong danh sách *Trợ năng → Ứng dụng ngân hàng* (chọn sẵn các app ngân hàng / ví phổ biến có trong máy) vừa mở là IslandDrop tự tạm tắt Trợ năng (cần quyền tùy chọn ở mục dưới). **Bằng tay:** kéo thanh thông báo xuống, ở thông báo **IslandDrop đang chạy** bấm **"Tắt Trợ năng 5 phút"** (hoặc chạm ô **Trợ năng đảo**, hoặc nút trong trang Ứng dụng của đảo).
2. Dùng app ngân hàng.
3. Sau 5 phút Trợ năng **tự bật lại**. Muốn bật sớm: bấm **"Bật lại ngay"** trong cùng thông báo.

Khay kéo thả ảnh/chữ không cần Trợ năng nên vẫn chạy khi tắt.

### (Tùy chọn) Cho app tự bật lại Trợ năng

Nếu có máy tính và cáp, chạy một lần lệnh sau thì app **tự bật lại Trợ năng** mỗi khi bị hệ thống ngắt, không cần bạn bấm gì:

```bash
adb shell pm grant vn.islanddrop android.permission.WRITE_SECURE_SETTINGS
```

Quyền này cho phép app sửa cài đặt bảo mật; IslandDrop chỉ dùng nó để tắt/bật lại **đúng dịch vụ Trợ năng của chính nó**, không đụng tới app khác. Thu hồi bằng `adb shell pm revoke vn.islanddrop android.permission.WRITE_SECURE_SETTINGS` hoặc gỡ app.

> ⚠️ Bản build hiện tại là bản **debug**. Play Protect có thể cảnh báo khi cài — đây là cảnh báo chung cho app không tải từ CH Play.

Muốn tắt: mở app → **TẮT khay kéo thả**. Muốn gỡ: gỡ như mọi app khác, máy trở lại như cũ.

---

## 🔐 Quyền và lý do

| Quyền | Để làm gì |
|---|---|
| Hiển thị trên ứng dụng khác | Vẽ khay ở mép trên màn hình. |
| Dịch vụ chạy nền (foreground service) | Giữ khay luôn sẵn sàng; hiện một thông báo nhỏ "IslandDrop đang chạy". |
| Trợ năng *(tùy chọn)* | Nhận biết khi bạn giữ ảnh trong Thư viện Tecno, hoặc bấm nút "Sao chép". **Không chặn hay thay đổi thao tác chạm.** |
| Đọc ảnh *(tùy chọn)* | Tìm đúng tấm ảnh bạn đang xem để gửi. |
| Khởi động cùng máy | Tự bật lại khay sau khi khởi động máy, nếu bạn đã bật trước đó. |
| Truy cập thông báo *(tùy chọn)* | Đọc **bài nhạc đang phát** (tên, ảnh bìa, điều khiển) cho đảo. IslandDrop chỉ dùng phiên phát nhạc, **không đọc nội dung thông báo**. |
| Sửa cài đặt bảo mật *(tùy chọn, chỉ cấp qua adb)* | Tự bật lại Trợ năng của IslandDrop khi hệ thống ngắt nó. |

| Internet | **Chỉ** cho: lời bài hát (lrclib.net, gửi tên bài + ca sĩ), thời tiết (open-meteo.com, gửi tên thành phố bạn gõ), và 2 mục tùy chọn bạn tự bật: thông báo nhà (máy chủ MQTT của nhà bạn) và đồng bộ (kho GitHub riêng tư của bạn). |
| Báo thức chính xác | Nhắc nhở đúng giờ. |

Không quảng cáo, không thống kê, không đọc nội dung thông báo của app khác. Chi tiết: [PRIVACY.md](PRIVACY.md).

---

## 🛠 Tự build từ mã nguồn

Cần **JDK 17** và **Android SDK** (platform 36).

```bash
git clone https://github.com/ThaiDat-deptrai/Islandrop-By-Thai_Dat_Dep_Zai.git
cd Islandrop-By-Thai_Dat_Dep_Zai
# tạo local.properties trỏ tới Android SDK, ví dụ:
# sdk.dir=C\:\\Users\\<bạn>\\AppData\\Local\\Android\\Sdk
./gradlew assembleDebug          # Windows: gradlew.bat assembleDebug
```

File cài nằm ở `app/build/outputs/apk/debug/app-debug.apk`. Cài qua cáp:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Bật nhanh từ máy tính (sau khi đã cấp quyền hiển thị trên app khác):

```bash
adb shell am start -n vn.islanddrop/.MainActivity --ez start true
```

Xem log của app (ghi ra file vì log hệ thống HiOS xoay vòng rất nhanh):

```bash
adb shell run-as vn.islanddrop cat files/log.txt
```

---

## 🗂 Cấu trúc mã nguồn

```
app/src/main/java/vn/islanddrop/
├── DropService.java        Dịch vụ nền: giữ cửa sổ overlay, điều phối khay
├── IslandView.java         Khay hình viên thuốc: vẽ, lò xo, kéo thả, chạm, cuộn
├── Spring.java             Lò xo vật lý cho chuyển động
├── ShareTargets.java       Danh sách app nhận chia sẻ, sắp xếp, ghim/ẩn
├── DropActivity.java       Màn hình trong suốt nhận quyền đọc nội dung vừa thả
├── Sharer.java             Chép tệp và mở app đích (ACTION_SEND)
├── ShareProvider.java      Cung cấp tệp đã chép cho app nhận (chỉ đọc)
├── ViewerWatcher.java      Trợ năng: giữ ảnh trong Thư viện, nút Sao chép
├── ViewerMatcher.java      Nhận ra ảnh đang xem bằng so màu với ảnh thu nhỏ
├── FlyView.java            Hiệu ứng ảnh bay lên đảo
├── ClipReadActivity.java   Đọc bộ nhớ tạm ngay sau khi bấm Sao chép
├── AppPickerActivity.java  Màn hình "Thêm app" (ghim / ẩn)
├── MainActivity.java       Màn hình cài đặt, xin quyền
├── BootReceiver.java       Tự bật lại sau khởi động / cập nhật
├── A11yToggle.java         Bật/tắt Trợ năng của chính app (WRITE_SECURE_SETTINGS)
├── A11yTile.java           Ô cài đặt nhanh "Trợ năng đảo"
├── IslandTile.java         Ô cài đặt nhanh "Đảo luôn hiện"
├── QuickApps.java          Danh sách app mở nhanh trên đảo
├── PillView.java           Viên đảo luôn hiện kiểu Atoll: aura, bóng, bọng nhạc, karaoke, sự kiện, lò xo
├── Characters.java         38 nhân vật + 7 cảm xúc (chuyển từ Atoll)
├── Themes.java · Seasons.java  19 chủ đề, cảnh 4 mùa
├── PanelView.java          Bảng mở rộng 8 trang (vuốt ngang, sắp xếp / ẩn được)
├── PanelWidgets.java       Đĩa than, thanh trượt dẻo, sóng nhạc, vòng hẹn giờ, khung lời bài hát
├── Lyrics.java             Lời bài hát LRCLIB
├── Weather.java            Thời tiết Open-Meteo
├── Store.java · ReminderReceiver.java  Ghi chú, bộ nhớ tạm, nhắc nhở
├── SysEvents.java          Đèn báo camera / micro, tai nghe, chuông, pin
├── BankApps.java           Danh sách app ngân hàng (tự tắt Trợ năng)
├── HomeLink.java           Thông báo nhà thông minh (MQTT TLS)
├── GitSync.java            Đồng bộ với Atoll qua GitHub
├── GlassUi.java            Bộ giao diện kính cho app cài đặt
├── MediaListener.java      Đọc nhạc đang phát (MediaSession)
├── MediaState.java         Trạng thái bài nhạc
├── App.java                Ghi nguyên nhân crash ra files/crash.txt
└── L.java                  Ghi log ra file
```

Cách hoạt động chi tiết: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

---

## ⚠️ Giới hạn đã biết

- **Giữ ảnh đang xem rồi kéo liền một mạch như Vivo là không làm được**: trong lúc ngón tay đang giữ, Thư viện nắm cử động đó và Android không cho app khác theo dõi. Vì vậy khay mở ra để **chạm** chọn app.
- Nhận ra ảnh đang xem tốt nhất khi **thanh ngày giờ phía trên đang hiện** và ảnh **không bị phóng to**.
- Ảnh có chủ thể rõ (người, vật): Thư viện Tecno tự cắt chủ thể và cho kéo phần đó — khi ấy thứ được gửi là phần đã cắt.
- Thẻ "Đã sao chép" nhận biết nút theo chữ **"Sao chép" / "Copy"**. Nút chỉ có icon có thể không được nhận. Thanh chọn chữ của Gmail không báo sự kiện bấm — dùng cách **kéo chữ đã bôi đen** thay thế.
- Lúc bấm Sao chép, màn hình có thể chớp nhẹ (một màn hình trong suốt mở ra trong tích tắc để đọc bộ nhớ tạm, vì Android 10+ chỉ cho app đang được focus đọc).

---

## 📄 Tài liệu khác

- [CHANGELOG.md](CHANGELOG.md) — lịch sử thay đổi
- [PRIVACY.md](PRIVACY.md) — quyền riêng tư
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — kiến trúc, cách hoạt động
- [CONTRIBUTING.md](CONTRIBUTING.md) — đóng góp
- [SECURITY.md](SECURITY.md) — báo lỗi bảo mật

## 📜 Giấy phép

[MIT](LICENSE) © 2026 ThaiDat-deptrai

Viên đảo luôn hiện (hoạt ảnh, 38 nhân vật, cảm xúc) được chuyển từ **[Atoll — Dynamic Island cho Windows](https://github.com/Fuwni/dynamic-island-windows)** (MIT © 2026 mykolaichechelnytskyi). Chi tiết: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
