# Việc game (GameChecklist)

App Android (Kotlin + Jetpack Compose) nhắc việc hằng ngày/tuần/tháng trong các game.
Reset theo giờ điện thoại (mặc định 0:00), lưu local, nhắc bằng AlarmManager.

## Chạy
1. Mở Android Studio -> Open -> chọn thư mục `GameChecklist`.
2. Chờ Gradle sync (cần JDK 17 trở lên; Android Studio có sẵn).
3. Cắm điện thoại (bật USB debugging) -> Run.
4. Lần đầu mở app, cho phép quyền thông báo.

Build APK: `./gradlew assembleDebug` -> app/build/outputs/apk/debug/app-debug.apk

## Cấu trúc
- `Logic.kt`: model, tính kỳ reset, lưu JSON, dữ liệu mẫu (sửa `seedData()` để đổi game/việc mặc định)
- `Notifier.kt`: đặt báo thức, receiver nhắc việc, receiver sau khi khởi động máy
- `MainActivity.kt`: Store + giao diện Compose

## Phiên bản
AGP 8.7.3, Gradle 8.10.2, Kotlin 2.0.21, Compose BOM 2024.10.01, compileSdk 35, minSdk 26.
Android Studio mới có thể gợi ý nâng cấp, cứ chấp nhận.
