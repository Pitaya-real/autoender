# AutoEnder (Fabric 1.21.11)

Mod client: tự farm Enderman → lấy Ender Pearl từ rương → dò giá /ah → /ah sell.

## Build
**Có máy tính:** cài JDK 21 + Gradle 9.2.1, chạy `gradle build` → file `build/libs/autoender-1.0.0.jar`.
**Build bằng GitHub:** tạo repo (nên chọn Private), tải toàn bộ thư mục này lên (gồm cả thư mục `.github`). Mỗi lần push, vào tab *Actions* → lần chạy mới nhất → cuối trang mục *Artifacts* → tải `autoender-jar`.
Muốn có file ở mục *Releases*: tạo release mới với tag dạng `v1.0.0` (Releases → Draft a new release → Choose a tag → gõ `v1.0.0` → Publish). Workflow sẽ tự build và đính file .jar vào release.
Cần cài thêm Fabric Loader 0.18+ và Fabric API cho 1.21.11 khi chơi.
Nếu build báo sai phiên bản, sửa `gradle.properties` theo https://fabricmc.net/develop

## Dùng
- Mở bảng cài đặt: phím **K** hoặc `/autoender gui`
- Bật/tắt khẩn cấp: phím **R** hoặc `/autoender toggle`
- Lệnh: `setfarm [bán kính]`, `setchest` (nhìn vào rương), `pricemode <market|fixed>`, `setprice`, `setundercut`, `setmin`, `setinterval <tick>`, `status`, `gui`
- Config: `config/autoender/config.json`
