# AGENTS.md: hướng dẫn cho AI làm việc với IslandDrop

File này dành cho AI (Claude, Codex, Copilot…) chưa từng thấy dự án. Đọc xong phải đủ hiểu để tự sửa lỗi.
Đọc thêm: `README.md` (tính năng, quyền, giới hạn đã biết), `docs/ARCHITECTURE.md` (kỹ thuật lõi),
`CHANGELOG.md` (lịch sử, có ghi nguyên nhân các lỗi đã sửa).

Người dùng nói **tiếng Việt**, là học sinh, thích trả lời ngắn và dễ hiểu.

> Thư mục cha `D:\file lạ\` có `AGENTS.md` / `CLAUDE.md` / `TASKS.md` riêng cho **dự án khác** (mod Windhawk
> `dynamic-island-vn.wh.cpp`, chia việc Claude/Antigravity). Các quy tắc đó **không** áp dụng cho IslandDrop.

---

## 1. App là gì

App Android, viết bằng Java, không cần root. Nó vẽ một "đảo" (Dynamic Island) ở lỗ camera:
- **Khay kéo thả:** kéo ảnh/chữ lên đảo để chia sẻ sang app khác.
- **Giữ ảnh đang xem:** dành cho Thư viện HiOS (`com.gallery20`).
- **Thẻ "Đã sao chép".**
- **Viên đảo luôn hiện kiểu Atoll:** nhạc, karaoke, hẹn giờ, pin, cuộc gọi, Maps, báo thức…
- **Bảng đảo 8 trang:** nhạc, thời tiết, hẹn giờ, ghi chú, bộ nhớ tạm, nhắc nhở, ứng dụng, hệ thống, nhà.
- **38 nhân vật và 19 chủ đề:** chuyển từ Atoll, giấy phép MIT, xem `THIRD_PARTY_NOTICES.md`.
- **Nối với nhà thông minh HomeGlass (tùy chọn):** nhận thông báo, bật/tắt đèn.
- **Đồng bộ với Atoll trên Windows qua GitHub (tùy chọn).** Người dùng đã bỏ không dùng, nhưng code vẫn còn.

- Repo công khai: https://github.com/ThaiDat-deptrai/Islandrop-By-Thai_Dat_Dep_Zai, nhánh `main`.
- Máy thử chính: **Tecno Camon 30 5G (CL6), Android 16, HiOS 16.3, 120 Hz**. Điện thoại thường cắm cáp, đã bật USB debugging.
- Package `vn.islanddrop`.

## 2. Bản đồ mã nguồn

Mọi code nằm trong `app/src/main/java/vn/islanddrop/`, một package phẳng. Danh sách đầy đủ ở
README mục "Cấu trúc mã nguồn". README thiếu 2 file:
- `IslandSettings.java`: cài đặt hiển thị của đảo (đọc nhanh từ SharedPreferences `MainActivity.PREFS`).
- `PhoneWatch.java`: theo dõi cuộc gọi, lịch hẹn, báo thức cho viên đảo.

Các file trung tâm:

| File | Vai trò |
|---|---|
| `DropService.java` | Dịch vụ nền: giữ cửa sổ overlay, điều phối mọi thứ (khay, viên đảo, HomeLink) |
| `IslandView.java` | Khay kéo thả: vẽ, lò xo, nhận `DragEvent`, cuộn |
| `PillView.java` | Viên đảo luôn hiện: nhạc, sự kiện, nhân vật |
| `PanelView.java`, `PanelWidgets.java` | Bảng mở rộng 8 trang |
| `ViewerWatcher.java`, `ViewerMatcher.java` | Dịch vụ Trợ năng: giữ ảnh đang xem, nút Sao chép |
| `MainActivity.java`, `GlassUi.java` | App cài đặt (giao diện kính tự vẽ) |
| `HomeLink.java` | Client MQTT 3.1.1 **tự viết** trên `SSLSocket` (TLS 8883, kiểm tên máy chủ) |
| `GitSync.java` | Đồng bộ ghi chú / nhắc nhở / chủ đề qua GitHub Contents API |
| `App.java`, `L.java` | Ghi crash ra `files/crash.txt`, log ra `files/log.txt` |
| `res/` | Giao diện, chuỗi tiếng Việt |

## 3. Build / cài / gỡ lỗi

Môi trường trên máy người dùng:
- JDK 17 ở `C:\Program Files\Microsoft\jdk-17.0.21.102-hotspot`.
- Android SDK ở `C:\Users\admin\AppData\Local\Android\Sdk`. File `local.properties` không đưa lên git.
- Gradle 8.14.3 (wrapper), AGP 8.13.0, compileSdk/targetSdk 36, minSdk 29, Java 17.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Microsoft\jdk-17.0.21.102-hotspot'
.\gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n vn.islanddrop/.MainActivity --ez start true
adb shell run-as vn.islanddrop cat files/log.txt      # log của app (log HiOS xoay vòng rất nhanh)
adb shell run-as vn.islanddrop cat files/crash.txt    # nguyên nhân crash gần nhất
```

- Bản phát hành hiện là bản **debug**, chưa có khóa ký release. Nếu sau này tạo khóa thì đặt **ngoài git**:
  `.gitignore` đã chặn `*.jks`, `*.keystore`, `keystore.properties`.
- Repo không có bộ test tự động. Sửa xong phải **thử trên máy thật**:
  - khay ẩn thì không cản chạm;
  - kéo không giật;
  - từ chối quyền không crash;
  - xoay ngang thì đảo ẩn.

## 4. Phiên bản và phát hành

- Tăng `versionCode` và `versionName` trong `app/build.gradle` (hiện là 11 / `1.8`).
- Thêm mục mới vào đầu `CHANGELOG.md` (định dạng Keep a Changelog, tiếng Việt, ghi rõ nguyên nhân lỗi đã sửa).
- Thêm quyền hoặc kết nối mạng mới thì **phải** cập nhật `PRIVACY.md` và bảng quyền trong `README.md`.
- Commit lên `main` rồi push. APK đính kèm GitHub Releases nếu người dùng muốn.

## 5. Quy tắc cứng

1. **Không thêm thư viện ngoài**, kể cả AndroidX. Chỉ dùng Android SDK thuần (MQTT, HTTP, JSON đều tự viết).
2. Comment và chuỗi hiển thị viết **tiếng Việt**. Giữ phong cách code hiện có.
3. **Không** đưa mật khẩu MQTT, token GitHub, tên máy chủ MQTT thật vào code, test, log hay commit.
   Máy chủ MQTT do người dùng nhập trong app, không ghi cứng (repo công khai). Mật khẩu và token chỉ
   nằm trong SharedPreferences trên máy (`MODE_PRIVATE`, ví dụ `gs_token`). `L.java` không được log chúng.
4. Khi rảnh, cửa sổ overlay phải **không cản chạm**: `FLAG_NOT_TOUCHABLE` + `alpha ≤ 0.8`. Từ Android 12,
   overlay có độ mờ cao hơn 0.8 sẽ chặn chạm của app khác. Đây là lỗi nặng nhất có thể gây ra.
5. Mọi callback kéo thả / Trợ năng phải bọc `try/catch`, lỗi chỉ ghi log. Crash ở đây sẽ làm Android
   ngắt Trợ năng, và người dùng phải bật lại bằng tay.
6. Trợ năng **không** được né cơ chế bảo vệ của app ngân hàng. Chỉ tự tắt Trợ năng của chính app
   (`A11yToggle`, cần quyền `WRITE_SECURE_SETTINGS` cấp qua adb).
7. `MediaListener` (NotificationListenerService) chỉ dùng phiên nhạc và thông báo Google Maps.
   **Không đọc nội dung thông báo** của app khác.
8. `ShareProvider` chỉ cho đọc và phải chặn path traversal.
9. HomeGlass: tài khoản `island` **chỉ đọc**, chỉ nghe `hg/notify`. Điều khiển đèn dùng tài khoản riêng
   (mặc định `island-ctl`), chỉ gửi `hg/dev/<key>/set` với `{"v":1,"on":…}`. Lệnh xếp hàng cách nhau
   **≥ 125 ms**, vì EMQX miễn phí giới hạn 10 tin/giây. Đặc tả chung nằm ở repo HomeGlass,
   file `docs/thong-bao-dao.md`.
10. Tính năng **mới** chỉ code khi người dùng nói "chốt". Sửa lỗi thì làm được ngay.

## 6. Bẫy và lỗi từng gặp

- `DragEvent` bị tái sử dụng ngay sau khi `onDragEvent` trả về, nên phải `startActivity(DropActivity)` ngay
  trong callback. Chỉ Activity mới gọi được `requestDragAndDropPermissions`.
- Android 10+ chỉ cho app đang focus đọc bộ nhớ tạm, nên dùng `ClipReadActivity` trong suốt. Activity này
  tự đóng sau 1,2 giây nếu không có focus, và màn hình có thể chớp nhẹ.
- Không theo dõi được ngón tay đang giữ trong app khác. Vì vậy "giữ ảnh đang xem" dùng toast "không cắt
  được chủ thể", chụp màn hình rồi so màu (`ViewerMatcher`, ngưỡng sai khác ≤ 16).
- **StackOverflowError** (sửa ở 1.7): trang Nhắc nhở dựng lại vô tận theo bộ đếm nhịp. Nay cập nhật theo
  đồng hồ thật và chặn dựng lại lồng nhau. Đừng cho trang tự dựng lại theo bộ đếm.
- Khay cuộn quá nhanh ở mép (sửa ở 1.7): vùng mép 34 dp, giữ 0,35 s mới cuộn, tối đa 640 dp/s.
- Lời bài hát: lỗi mạng không được nhớ thành "không có lời".
- HiOS hay giết app nền. Hệ thống giết app thì Trợ năng bị ngắt và không tự bật lại: app hiện thông báo
  "Bấm để bật lại".
- Thẻ "Đã sao chép" nhận nút theo chữ "Sao chép"/"Copy". Nút chỉ có icon và thanh chọn chữ của Gmail
  không nhận được.

**Giữ file này luôn đúng:** đổi kiến trúc, lệnh, quy tắc hay phiên bản thì sửa AGENTS.md trong cùng commit.
