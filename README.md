# Trình Duyệt (nhẹ, giao diện tối, tối đa 2 tab) cho Android 7+ — bản 4.0

Dùng WebView có sẵn của hệ thống, không thư viện ngoài.

## Tính năng
- Tối đa 2 tab. Mở tab thứ 3 thì hỏi đóng tab nào.
- Tìm kiếm bằng Google từ thanh địa chỉ ở trên.
- Lịch sử (300 mục mới nhất), xem và xóa trong menu.
- Chặn quảng cáo theo tên miền: bộ cơ bản + hostsVN (bigdargon, giấy phép MIT, nén còn 8 byte/tên miền),
  chặn popup tự bật.
- Giao diện app luôn tối.
- Kéo trang xuống khi đang ở đầu trang để tải lại.
- Video toàn màn hình tự xoay ngang, giữ sáng màn hình.
- Chế độ Máy tính / Điện thoại, xóa cache và cookie.
- Có thể đặt làm trình duyệt mở link từ app khác.

## Mới ở bản 4.0
- Đổi tên app thành "Trình Duyệt", icon mới (quả địa cầu), phiên bản 4.0.
- Ẩn phần tử quảng cáo kiểu uBlock (assets/cosmetic.js): ẩn banner, khung quảng cáo, catfish, widget
  quảng cáo phổ biến (kể cả web Việt: quang-cao, ads_pc, pop-banner...), do chính trang phát cũng ẩn được.
- Tự gỡ lớp phủ vô hình phủ kín màn hình (chạm đâu cũng bật popup), mở lại cuộn trang bị khóa.
- Chặn tài nguyên phụ theo mẫu đường dẫn (/ads/, /pagead/, /popunder...), không chặn trang chính.
- Thêm nhiều tên miền quảng cáo/popup/push vào bộ chặn cơ bản.
- Các tính năng chặn này tắt/bật cùng mục "Chặn quảng cáo". Sửa danh sách ẩn trong assets/cosmetic.js (biến SEL).

## Mới ở bản 3.0
- Menu "Chạm vào quảng cáo để chặn": chạm vào popup/video quảng cáo trong trang, chọn tên miền để chặn,
  hoặc chỉ ẩn lần này. Quảng cáo do chính trang phát thì chỉ ẩn được. Không dùng được khi video đang toàn màn hình.
- Tên miền tự chặn là vĩnh viễn: không có nút bỏ chặn, vẫn chặn khi tắt "Chặn quảng cáo".
  Gỡ app hoặc xóa dữ liệu app thì mất danh sách.
- Mỗi lúc chỉ xử lý 1 popup. Hộp thoại popup có "Mở", "Bỏ qua", "Chặn vĩnh viễn".
- Chỉ đo độ dài video khi bấm mở trình phát. Video trong iframe có thể không tự hiện nút, hãy dùng menu.
- Mở trình phát thì giải phóng trang web, thoát ra thì tải lại.
- Chế độ nhẹ: tắt ảnh và/hoặc JavaScript.
- Lưu tab mỗi lần mở trang; sau khi văng thì chờ bấm mới tải lại trang đó.
- Lịch sử ghi ngầm; ấn giữ để xóa từng mục hoặc cả một trang.
- Bỏ userscript và nền web Sáng/Tối.

## Cập nhật hostsVN
`git clone --depth 1 https://github.com/bigdargon/hostsVN` rồi `python3 tools/make_hosts.py hostsVN/hosts`.

## Mới ở bản 2.0
### Tự bỏ tab nền khi thiếu RAM
- App kiểm tra RAM mỗi 10 giây, khi mở tab mới, và khi hệ thống báo thiếu bộ nhớ (onTrimMemory).
- Thiếu RAM thì hủy WebView của tab nền, chỉ giữ địa chỉ và tiêu đề. Tab đó ghi "(ngủ)" trong danh sách tab,
  bấm vào thì tải lại trang.
- Bật/tắt trong menu: "Tự bỏ tab nền khi thiếu RAM". Muốn nhạy hơn thì tăng MEM_MARGIN trong MainActivity.java.
- Khi mở trình phát video, tab nền cũng được bỏ để dành RAM.

### Trình phát video
- Nếu trang có thẻ video dài từ 5 phút trở lên thì hiện nút "▶ Mở trình phát" ở góc dưới phải.
- Bấm nút: mở toàn màn hình, xoay ngang, chỉ hiện video (không hiện trang web).
- Nút: phát/tạm dừng, lùi/tiến 10 giây, thanh tua, chọn tốc độ phát (0.5x đến 2x), nút xoay ngang/dọc, nút thoát.
- Chạm 1 lần: ẩn/hiện nút. Chạm đúp bên trái/phải: lùi/tiến 10 giây (chạm liên tiếp thì cộng dồn).
- Vuốt lên/xuống ở nửa phải màn hình: chỉnh âm lượng (không có chỉnh độ sáng).
- Nhấn giữ: tăng tốc 2x, thả ra về tốc độ cũ.
- Menu "Mở trình phát video": đo các link bắt được rồi mở video dài nhất, kể cả dưới 5 phút (dùng khi nút không tự hiện).
- Cách phát hiện: ghi lại các link .m3u8/.mp4/.webm... mà trang tải (kể cả trong iframe), đồng thời script trong
  trang báo thẻ video dài hơn 300 giây. Độ dài các link chỉ được đo khi mở trình phát. Trình phát dùng
  MediaPlayer của hệ thống.

## Giới hạn
- Không phát được nội dung DRM (Netflix, Disney+...). Phim trên web thường (mp4, HLS) chạy bình thường.
- Chất lượng hiển thị phụ thuộc phiên bản Android System WebView trên máy.
- Trình phát chỉ phát được link mp4/webm và HLS (.m3u8) mà MediaPlayer của Android hỗ trợ. Video chạy bằng
  DASH (.mpd), HLS dạng fMP4 hoặc nguồn blob không có link mạng đi kèm thì không mở được trong trình phát.
- Video trong iframe khác tên miền: nút không tự hiện, dùng menu "Mở trình phát video".

## Build
Upload lên GitHub (nhớ có .github/workflows/build.yml), chạy workflow "Build APK",
tải file ở mục Artifacts.
