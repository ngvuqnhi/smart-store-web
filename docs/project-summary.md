# Tổng quan Smart Store Web

Smart Store Web là website hỗ trợ tìm kiếm sản phẩm công nghệ, so sánh giá cùng cấu hình giữa các nhà bán, hỏi trợ lý AI và chuyển người dùng sang trang nhà bán để mua. Website chạy trên catalog thật do pipeline của nhóm dữ liệu thu thập từ 6 nhà bán: FPT Shop, CellphoneS, Phong Vũ, Thuận Computer, Hoàng Hà Mobile và Phúc Anh.

Tài liệu kỹ thuật chi tiết: [kiến trúc](architecture.md), [database](database.md), [API](api-contracts.md), [sơ đồ thiết kế](diagrams.md).

## 1. Phạm vi và quy tắc nghiệp vụ

- Website dừng ở tìm kiếm, so sánh, tư vấn qua trợ lý AI và chuyển sang nhà bán; không xử lý đơn hàng, thanh toán hay vận chuyển.
- Nhà bán là nguồn dữ liệu, không phải tài khoản: không có chức năng nhà bán tự sửa giá hay Admin duyệt giá.
- Catalog do pipeline ghi, web chỉ đọc. Mỗi trang nhà bán là một sản phẩm; web so sánh giá các sản phẩm cùng model (`product_group_key`) và **cùng cấu hình** (RAM, ổ cứng, CPU).
- Tài khoản có hai vai trò CUSTOMER và ADMIN. Khách chưa đăng nhập dùng được mọi chức năng công khai; dữ liệu cá nhân cần phiên đăng nhập.
- Giỏ nhu cầu, sản phẩm yêu thích, hồ sơ sở thích, lịch sử và hội thoại lưu trong database theo tài khoản; đăng xuất không xóa các dữ liệu này.
- Tiền dùng `NUMERIC`/`BigDecimal`, đơn vị VND; giá 0 hoặc NULL là chưa có giá, hiện "Liên hệ nhà bán". Không dùng tồn kho vì dữ liệu các nhà bán không đồng đều. Số lượng trong giỏ là nhu cầu, không giữ hàng.

## 2. Đối tượng sử dụng

| Đối tượng | Quyền |
| --- | --- |
| Khách chưa đăng nhập | Xem, tìm, lọc, sắp xếp sản phẩm; xem chi tiết, thông số, bảo hành theo nhà bán, lịch sử giá, nhà cung cấp; so sánh giá và so sánh thông số; xem trang Trợ lý AI (hỏi cần đăng nhập); mở trang nhà bán; đăng ký, xác thực, đặt lại mật khẩu |
| Khách hàng đã đăng nhập | Các chức năng công khai; khảo sát sở thích, giỏ nhu cầu, sản phẩm yêu thích, lịch sử, hồ sơ, đổi email/số điện thoại/mật khẩu, chat tư vấn |
| Quản trị viên | Thống kê, quản lý vai trò và trạng thái tài khoản, kiểm tra độ mới dữ liệu theo nhà bán; cập nhật hồ sơ, đổi email/số điện thoại/mật khẩu, đặt lại mật khẩu; xem cửa hàng nhưng không dùng giỏ, yêu thích hay chat |
| Pipeline của nhóm dữ liệu | Công bố catalog và giá vào database dùng chung |

## 3. Chức năng

Gồm 28 use case trên [sơ đồ use case](diagrams/use-case-final.drawio) và trang Trợ lý AI (mục 12, giao diện của use case Chat tư vấn sản phẩm). Ánh xạ từng chức năng sang dữ liệu ở [diagrams.md](diagrams.md#5-đối-chiếu-use-case--dữ-liệu).

| # | Chức năng | Hành vi |
| --- | --- | --- |
| 1 | Xem danh sách sản phẩm | Mỗi model cùng cấu hình một thẻ, ghi số nơi bán và giá tốt nhất; 24 thẻ mỗi trang |
| 2 | Tìm kiếm sản phẩm | Tìm không dấu theo tên, hãng, danh mục; mọi từ phải khớp |
| 3 | Lọc sản phẩm | Theo danh mục (gồm danh mục con), hãng, RAM, bộ nhớ, CPU, GPU, nhà bán và khoảng giá |
| 4 | Sắp xếp sản phẩm | Nổi bật, giá tăng, giá giảm, theo đúng giá trên thẻ |
| 5 | Xem chi tiết sản phẩm | Giá tại nhà bán đang xem kèm nhãn độ mới ("Dữ liệu cũ" khi ghi nhận từ 3 ngày trở lên), gợi ý "Rẻ hơn tại…", chọn phiên bản dung lượng, kích thước màn hình (tivi, màn hình), Wi-Fi/5G (máy tính bảng), SKU cấu hình (laptop, PC cùng mã gốc) của cùng dòng máy, bảng giá mỗi nhà bán một dòng, thông số, mô tả sản phẩm, sản phẩm liên quan. Thanh thông tin nhanh: Mô tả, Thông số (đầy đủ, chia nhóm), So sánh, Bảo hành, Yêu thích |
| 6 | Xem thông tin bảo hành theo nhà bán | Bảo hành do từng nhà bán công bố cho cùng model; nhà bán đang xem đứng đầu, nhà bán chưa ghi thì báo rõ |
| 7 | So sánh giá cùng cấu hình | Trên trang chi tiết và trang so sánh nhà cung cấp; tách nhóm khi RAM, ổ cứng hoặc CPU khác nhau |
| 8 | So sánh thông số nhiều sản phẩm | Tối đa 3 sản phẩm cùng danh mục lớn; thanh so sánh có ô thêm sản phẩm; bảng thông số theo nhóm, tô dòng khác nhau, lọc "Chỉ xem điểm khác biệt" |
| 9 | Xem lịch sử giá | Biểu đồ giá theo thời gian và bảng mốc giá |
| 10 | Xem thông tin nhà cung cấp | Số tin đăng và danh sách chào bán có phân trang |
| 11 | Mở trang sản phẩm tại nhà cung cấp | Chuyển hướng tới URL sản phẩm của nhà bán |
| 12 | Trang Trợ lý AI | Menu "Trợ lý AI" (`/assistant`), thay trang Đề xuất AI từ 13/12/2026: giao diện chat toàn trang, cột trái là lịch sử hội thoại, cuộc trò chuyện mới, câu hỏi gợi ý; trả lời kèm các bước và thẻ sản phẩm (giá, nơi bán, thông số lấy từ catalog Smart Store, lý do AI chọn) có nút Lưu/Thêm vào giỏ |
| 13 | Đăng ký tài khoản | Email và số điện thoại bắt buộc, duy nhất; sau đó chuyển sang bước xác thực |
| 14 | Xác thực email hoặc số điện thoại | Chọn nhận mã qua email hoặc SMS; mã 6 chữ số, hết hạn 10 phút, sai tối đa 5 lần; đúng mã thì tự đăng nhập |
| 15 | Đăng nhập | Bằng email hoặc số điện thoại; xong thì quay lại trang đang xem, không có thì về trang chủ (admin vào trang quản trị) |
| 16 | Đặt lại mật khẩu khi quên | Mã gửi tới kênh đã xác thực; luôn trả cùng một thông báo để không lộ tài khoản |
| 17 | Đăng xuất | Hủy phiên, giữ nguyên dữ liệu |
| 18 | Khảo sát sở thích mua sắm | 4 câu chọn thẻ (lĩnh vực, danh mục, thương hiệu, ngân sách), bắt buộc một lần, sửa được ở trang cá nhân; hiện chỉ lưu ở web, chưa gửi cho AI |
| 19 | Lưu và xem sản phẩm yêu thích | Nút trái tim trên thẻ và trang chi tiết; trang Yêu thích dùng cùng thẻ sản phẩm, sắp xếp theo mới lưu, giá, tên; tối đa 500 sản phẩm |
| 20 | Quản lý giỏ nhu cầu | Thêm, sửa số lượng 1–99, xóa; món không khả dụng nằm riêng cuối giỏ, không tính vào tổng |
| 21 | Xem lịch sử đã xem | Hoạt động gần nhất trên trang cá nhân, tải thêm theo trang |
| 22 | Xem lại và tiếp tục hội thoại | Lịch sử hội thoại theo tài khoản, ở cột trái trang Trợ lý AI và trên trang cá nhân |
| 23 | Cập nhật hồ sơ và tùy chọn theo dõi hành vi | Họ tên, tạm dừng ghi nhận hành vi; đổi email/số điện thoại cần mật khẩu hiện tại và mã xác thực; đổi mật khẩu cần mật khẩu hiện tại và nhập lại mật khẩu mới |
| 24 | Chat tư vấn sản phẩm | Gọi trợ lý AI (Shopping Advisor) khi có cấu hình: câu trả lời, các bước đã làm, sản phẩm gợi ý; không cấu hình thì chỉ báo chưa kết nối AI |
| 25 | Xem thẻ sản phẩm trong câu trả lời | Mỗi sản phẩm AI chọn một thẻ (số lượng do AI quyết định); sản phẩm Smart Store không có thì không hiện |
| 26 | Xem thống kê hoạt động website | 5 chỉ số tổng hợp |
| 27 | Quản lý tài khoản và phân quyền | Đổi vai trò và trạng thái; không tự khóa mình, luôn còn ít nhất một admin |
| 28 | Kiểm tra dữ liệu và thời điểm cập nhật giá | Số tin đăng, thời điểm ghi nhận giá và thời điểm pipeline thấy tin gần nhất theo nhà bán |
| 29 | Đọc catalog và giá do pipeline công bố | Web đọc trực tiếp các bảng `public` |

## 4. Luồng sử dụng chính

**Khám phá và so sánh.** Tìm hoặc lọc sản phẩm → mở chi tiết → xem giá tại nhà bán đang xem, bảng giá cùng cấu hình, thông số và bảo hành của từng nhà bán → đánh dấu so sánh hoặc lưu yêu thích → mở trang nhà bán để mua.

**Tài khoản.** Đăng ký bằng email và số điện thoại → chọn nhận mã qua email hoặc SMS → nhập mã, tự đăng nhập → làm khảo sát sở thích → quay lại trang đang xem trước khi đăng ký. Đăng nhập từ bất kỳ trang nào cũng quay lại đúng trang đó; vào thẳng trang đăng nhập thì về trang chủ.

**Lưu nhu cầu.** Thêm chào bán có giá vào giỏ hoặc lưu sản phẩm vào Yêu thích → đăng nhập lại trên thiết bị khác vẫn còn. Món chưa có giá hoặc tin đã rời catalog được giữ ở mục riêng để khách tự xử lý.

**Hỏi trợ lý AI.** Mở menu "Trợ lý AI" hoặc khung chat ở góc màn hình → kể nhu cầu, ngân sách → nhận câu trả lời kèm thẻ sản phẩm, lưu yêu thích hoặc thêm vào giỏ ngay trong câu trả lời. Hội thoại được lưu để xem lại.

**Quản trị.** Admin xem thống kê, kiểm tra độ mới dữ liệu theo nhà bán và quản lý tài khoản. Dữ liệu nguồn sai được chuyển cho nhóm dữ liệu xử lý.

## 5. Chất lượng và kiểm thử

- Mã nguồn chia theo chức năng, mỗi chức năng gồm `controller → service → repository`; `ArchitectureTest` kiểm tra tự động quy ước này.
- Kiểm thử Java chạy trên PostgreSQL thật với bản sao cấu trúc catalog; `WebsiteHttpTest` khởi động HTTP server thật để kiểm tra cookie, CSRF, template, tài nguyên và hành trình tài khoản. Kiểm thử JavaScript chạy script thật trên DOM giả (jsdom). ESLint, Prettier, Spotless và `check-schema.py` chạy trong CI mỗi lần push.
- Kết quả rà soát ngày 05/12/2026, lỗi đã sửa và giới hạn xác minh: [review-2026-12-05.md](review-2026-12-05.md).
- Web xử lý các đặc điểm của dữ liệu crawl khi hiển thị (danh mục trùng tên, nhóm model gom nhầm, tin trùng tên, thông số dạng mã, mô tả quảng cáo, ảnh logo) và báo lại cho nhóm dữ liệu trong [gold-data-requirements.md](gold-data-requirements.md).

## 6. Việc còn lại

| Hạng mục | Nội dung |
| --- | --- |
| Dữ liệu từ pipeline | Khóa ổn định giữa các lần nạp, chất lượng gom model, trường tình trạng máy (mới/trưng bày), ảnh và mô tả đúng sản phẩm, lịch cập nhật catalog trên Neon |
| Tích hợp AI | Trợ lý đã gọi Shopping Advisor API; chưa cá nhân hóa (hồ sơ sở thích chỉ lưu ở web, chưa gửi cho AI), chưa theo hành vi, tốc độ trả lời (30–70 giây mỗi câu) |
| Gửi sự kiện | Giao thức gửi `app.events` cho nhóm dữ liệu, xác nhận tiếp nhận, chính sách lưu trữ |
| Gửi email/SMS | Nối dịch vụ gửi thật thay `SimulatedCodeSender`, tắt `VERIFICATION_REVEAL_CODE` |
| Database | Tách quyền role cho migration, pipeline và web; xóa các bảng `public` trống không dùng sau khi nhóm dữ liệu xác nhận |
| Triển khai | Tài khoản admin production, giới hạn tốc độ đăng nhập, lưu phiên khi chạy nhiều instance |
