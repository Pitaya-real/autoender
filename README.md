# AutoEnder (Fabric, Minecraft 1.21.11)

Mod **client** cho Fabric: tự farm Enderman → lấy Ender Pearl từ rương → dò giá `/ah` (hoặc dùng giá cố định) → `/ah sell <giá>`, kèm bảng theo dõi tiền bán theo thời gian thực.

> ⚠️ Nhiều server cấm farm/bán tự động. Hãy kiểm tra luật server trước khi dùng và tự chịu trách nhiệm. Mod chỉ hoạt động bên trong Minecraft, không điều khiển máy tính hay ứng dụng khác. Phần lớn mã được viết với sự hỗ trợ của AI.

## Tính năng
- **Farm Enderman:** xoay góc nhìn mượt, đánh khi hồi đủ cooldown, tự quay về khu farm nếu đi quá bán kính.
- **Tự tìm đường (A\*)** tới rương: đi bộ, nhảy lên 1 block, rơi tối đa 3 block, tránh dung nham/lửa.
- **Lấy Ender Pearl** từ rương cho đến khi rương hết hoặc túi đầy (shift-click, tự chuyển sang kéo-thả nếu server chặn). Báo lý do dừng trong chat.
- **Dò giá `/ah`:** chỉ tính các stack đủ 16 viên, lấy giá thấp nhất, trừ mức giảm, không thấp hơn giá sàn. Hoặc dùng **giá cố định**.
- **Bán:** chỉ `/ah sell <giá>` các ô đủ 16 viên. Khi hotbar hết, mod tự mở túi đồ nhân vật để chuyển stack từ túi xuống hotbar rồi bán tiếp. Dừng khi server báo đầy slot.
- **Thống kê thời gian thực:** đếm tiền từ tin nhắn `... bought your Ender Pearl for $ ...`, thời gian chạy, số lần bán, tốc độ tiền/giờ; hiện ở góc trên bên trái màn hình. Có thể reset bất cứ lúc nào.
- **Tự tạm dừng** khi bạn mở chat/menu; chạy tiếp khi đóng.

## Phím tắt
| Phím | Chức năng |
|---|---|
| **K** | Mở bảng cài đặt (GUI) |
| **R** | Bật/tắt khẩn cấp (reset về IDLE) |

Có thể đổi phím trong Cài đặt → Điều khiển → AutoEnder.

## Lệnh `/autoender`
| Lệnh | Tác dụng |
|---|---|
| `toggle` | Bật/tắt mod |
| `setfarm [bán kính]` | Đặt tâm farm tại chỗ đang đứng |
| `setchest` | Đặt rương (nhìn thẳng vào rương) |
| `pricemode <market\|fixed>` | Dò giá /ah hoặc giá cố định |
| `setprice <số>` | Giá cố định (cho cả stack 16 viên) |
| `setundercut <số>` | Mức giảm so với giá sàn |
| `setmin <số>` | Giá sàn tối thiểu |
| `setinterval <tick>` | Chu kỳ kiểm tra rương (20 tick = 1 giây) |
| `resetstats` | Reset thời gian, tiền, số lần bán |
| `hud` | Bật/tắt bảng theo dõi |
| `status` | Xem trạng thái và thống kê |
| `gui` | Mở bảng cài đặt |

## Bảng cài đặt (GUI)
4 tab: **Vị trí** (farm, rương, bán kính), **Giá bán** (chế độ giá, giá cố định, mức giảm, giá sàn; nhập được `1.5k`, `2m`), **Thời gian** (delay, chờ GUI, timeout, chu kỳ kiểm tra rương), **Thống kê** (xem số liệu, Reset, bật/tắt bảng theo dõi). Bấm **Lưu** để áp dụng.

## Cấu hình mặc định
`farmRadius` 6 · `fixedSellPrice` 1500 · `undercutAmount` 500 · `minFloorPrice` 1000 · `actionTickDelay` 5 · `guiLoadWaitTicks` 20 · `stateTimeoutTicks` 600 · `farmCheckIntervalTicks` 6000 · `hudEnabled` true.
File cấu hình: `config/autoender/config.json`. Thống kê chỉ lưu trong bộ nhớ (tắt game là mất).

## Cài đặt khi chơi
1. Fabric Loader 0.18+ cho Minecraft 1.21.11.
2. Fabric API.
3. Bỏ file `autoender-1.0.0.jar` vào thư mục `mods`.
4. Vào game: `/autoender setfarm`, `/autoender setchest`, rồi bật bằng phím R hoặc `/autoender toggle`.

## Build
- **Máy tính:** JDK 21 + Gradle 9.2.1, chạy `gradle build` → `build/libs/autoender-1.0.0.jar`.
- **GitHub Actions:** đưa toàn bộ thư mục lên repo (gồm `.github/workflows/build.yml`), vào tab *Actions* → lần chạy mới nhất → *Artifacts* → tải `autoender-jar`. Tạo release có tag `v*` (ví dụ `v1.0.1`) để workflow tự đính file `.jar` vào *Releases*.
- Nếu build báo sai phiên bản, sửa `gradle.properties` theo https://fabricmc.net/develop

## Lưu ý khi chạy
- Giữ Minecraft ở màn hình chính; chạy nền (đặc biệt trên điện thoại) có thể làm game và mod dừng.
- Lần đầu hãy thử với ít pearl, đứng gần rương, sẵn sàng bấm R để tắt.
- Stack pearl lẻ (không đủ 16) sẽ không được bán.
- 
