# Trợ lý vẽ (DrawAssist)

Ứng dụng Android (Kotlin, Jetpack Compose, Material 3, CameraX, OpenCV) giúp vẽ theo ảnh:
chọn ảnh → camera dò trang tập vẽ → ảnh được đặt khớp vào vùng **dưới đường xé** theo thời gian thực.

## Cách hoạt động
1. CameraX gửi khung 640×480 → `PageDetector` (OpenCV: Otsu → bao lồi → 4 góc) dò trang giấy.
2. Đoán cạnh gáy lò xo (cạnh có nhiều điểm tối nhất) hoặc chọn tay.
3. Vùng vẽ = trang trừ dải gáy → đường xé (thanh trượt "Đường xé cách gáy", mặc định 6%).
4. `OverlayCanvas` dùng `Matrix.setPolyToPoly` (phối cảnh 4 điểm) để dán ảnh đúng vùng đó.
5. Làm mượt + chống rung; khung bất thường (tay che) bị bỏ qua; có nút **Khoá** và **Chỉnh tay 4 góc**.

## Build
- Android Studio: mở thư mục, Sync, Run (cần Gradle 8.9+, JDK 17).
- GitHub Actions: `.github/workflows/build.yml` build `assembleRelease`, APK nằm ở Artifacts.
- Chữ ký cố định `app/drawassist.keystore` (mật khẩu `drawassist`) -> cài đè được giữa các bản build.
