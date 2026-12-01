# Đối chiếu use case → ERD → schema

Đối chiếu code và dữ liệu thật ngày **25/11/2026** (thêm ba use case mới ngày 01/12/2026) (database `web_app` trên Neon, chép nguyên từ Supabase ngày 24/11) theo [use-case-final.drawio](diagrams/use-case-final.drawio). Đối chiếu đủ **28 use case đang chạy**; không suy ra mỗi chức năng hoặc actor phải có một bảng riêng. Từ 25/11 sơ đồ chỉ vẽ chức năng đang chạy: “Cá nhân hóa đề xuất” và “Gửi sự kiện hành vi sang hệ thống DE” đã bỏ khỏi sơ đồ (chưa làm, để tính sau; cột `personalized`, `synced_at` vẫn có trong database).

Catalog (danh mục, sản phẩm, nhóm model, tin đăng, giá, nhà bán, thông số) là các bảng `public` do pipeline của nhóm dữ liệu ghi; web chỉ đọc. Dữ liệu phát sinh từ website nằm ở schema `app`. Cột “Trạng thái hiện tại” mô tả mức đã chạy trên dữ liệu thật.

| Use case | Dữ liệu liên quan | Cách đáp ứng trong mô hình | Trạng thái hiện tại |
| --- | --- | --- | --- |
| Xem danh sách sản phẩm | public.products, product_listings, product_listing_snapshots, categories | Đọc catalog do pipeline ghi; mỗi model (product_group_key) một thẻ, ghi số nơi bán và giá tốt nhất. | Đã có, phân trang 24 thẻ/trang trên chỉ mục trong bộ nhớ (làm mới 10 phút). |
| Tìm kiếm sản phẩm | products, categories; app.events | Tìm không dấu, mọi từ phải khớp tên/hãng/danh mục. Ghi search nếu tracking được phép. | Đã có. |
| Lọc sản phẩm | categories, product_listing_snapshots | Lọc theo danh mục (gồm danh mục con, gộp mục trùng tên) và “chỉ còn hàng”; không tạo bảng bộ lọc. | Đã có; ngân sách, RAM, ổ cứng, hãng thuộc trang đề xuất. |
| Sắp xếp sản phẩm | products, product_listing_snapshots | Nổi bật (nhiều nơi bán, còn hàng, có ảnh, mới cập nhật), giá tăng, giá giảm; không tạo bảng sắp xếp. | Đã có. |
| Xem chi tiết sản phẩm | products, product_specifications, product_listings, snapshots; app.events | Thông tin của tin đang xem, thông số (mượn của tin cùng model nếu thiếu), “Thông tin thêm” đã lọc quảng cáo; ghi product_view theo tùy chọn tracking. | Đã có. Mỗi cấu hình là một sản phẩm riêng như pipeline tạo, không có bước chọn biến thể. |
| So sánh giá cùng cấu hình giữa các nhà cung cấp | products.product_group_key, product_specifications, product_listings, snapshots, retailers | So sánh các tin đăng cùng product_group_key **và cùng cấu hình** (RAM, ổ cứng, CPU đọc từ thông số, thiếu thì từ tên); mỗi nhà bán một dòng (tin trùng tên tuyệt đối của cùng nhà bán tính là một). | Đã có trên trang chi tiết và trang so sánh (model bán ở từ hai nhà bán). Nhóm lẫn cấu hình được tách theo cấu hình (dữ liệu thật: 2/346 nhóm), nhóm gom nhầm được tách theo mã máy trong tên. Máy trưng bày chưa được tách riêng (chờ chốt). |
| Xem lịch sử giá | product_listing_snapshots | Đọc các quan sát giá/tình trạng của một tin đăng theo observed_at. | Đã có biểu đồ giá dạng bậc thang (chấm rỗng là lần ghi nhận không mua được) và bảng mốc giá, mức tăng/giảm. |
| Xem thông tin nhà cung cấp | retailers, product_listings | Nhà bán là nguồn crawl, không có tài khoản thao tác. | Đã có 6 nhà bán thật, số tin đăng và danh sách chào bán có phân trang. |
| Nhận đề xuất sản phẩm và nhà cung cấp | app.recommendation_requests, recommendation_results; catalog | Lưu nhu cầu, bộ lọc, ngân sách và kết quả là các tin đăng. Khách có user_id NULL. | Provider mẫu (FALLBACK): lọc còn hàng, danh mục, ngân sách, hãng, RAM/ổ cứng; tối đa 10 kết quả; needs_text chỉ lưu, chưa diễn giải. Chờ AI. |
| Mở trang sản phẩm tại nhà cung cấp | product_listings.product_url; app.events | Chuyển sang trang nhà bán; outbound_click là sự kiện, không phải giao dịch. | Đã có redirect tới URL thật của nhà bán. |
| Đăng ký tài khoản | app.users | Tạo CUSTOMER với email (duy nhất, không phân biệt hoa thường) và số điện thoại (duy nhất, lưu dạng 0xxxxxxxxx), mật khẩu băm; chưa xác thực. | Đã có; xong thì chuyển sang trang xác thực. |
| Xác thực email hoặc số điện thoại | app.users.email_verified_at, phone_verified_at; app.verification_codes | Người dùng chọn nhận mã qua email hoặc SMS; mỗi lần gửi một mã 6 chữ số, chỉ lưu bản băm; hết hạn 10 phút, sai tối đa 5 lần, mã mới làm mã cũ hết hiệu lực. Đúng mã thì ghi thời điểm xác thực của kênh đó và tự đăng nhập; kênh còn lại xác thực sau ở trang cá nhân. | Đã có; email/SMS chưa gửi thật (ghi log, mã hiện trên trang khi bật `VERIFICATION_REVEAL_CODE`). Tài khoản có trước V6 coi như đã xác thực email. |
| Đăng nhập | app.users; phiên ở tầng ứng dụng | Nhận email hoặc số điện thoại; kiểm tra tài khoản ACTIVE, đã xác thực và tạo phiên. Không biến Đăng nhập thành một thực thể nghiệp vụ riêng. | Đã có Spring Security session; tài khoản chưa xác thực được chuyển tới trang xác thực; có hai tài khoản thử cố định. |
| Đặt lại mật khẩu khi quên | app.users.password_hash; app.verification_codes (RESET_PASSWORD) | Gửi mã tới email/số đã xác thực của tài khoản ACTIVE; mã đúng thì lưu mật khẩu mới. Luôn trả cùng một câu để không lộ email/số nào đã đăng ký. | Đã có (trang “Quên mật khẩu”). |
| Đăng xuất | phiên ở tầng ứng dụng | Hủy phiên; không xóa users, carts hoặc lịch sử. | Đã có POST logout và CSRF. |
| Khảo sát sở thích mua sắm | app.explicit_profiles; categories, products.brand | Mỗi tài khoản một hồ sơ do người dùng chọn: lĩnh vực 1–2 (mục đầu là chính), danh mục ≤ 4 và thương hiệu ≤ 3 lấy mã từ catalog, khoảng ngân sách; profile_version tăng mỗi lần lưu. Không phải bộ lọc. | Đã có (trang `/onboarding` bắt buộc một lần, sửa ở `/profile/preferences`; API nội bộ cho AI). |
| Lưu và xem sản phẩm yêu thích | app.favorites; products, product_listings, snapshots | Một dòng cho mỗi (tài khoản, sản phẩm); product_key là mã logic tới catalog; giá và tình trạng lấy theo catalog hiện tại. | Đã có (nút ♡, trang `/favorites`, tối đa 500). |
| So sánh thông số nhiều sản phẩm | products, product_specifications, product_listings, snapshots | Đọc catalog cho tối đa 3 sản phẩm cùng danh mục; RAM/ổ cứng theo cấu hình web đọc được, thông số nhà bán ghép theo tên và chia nhóm (CPU, RAM, lưu trữ, màn hình...). Không lưu database. | Đã có (trang `/compare`, thanh so sánh có ô thêm sản phẩm, ai cũng dùng được). |
| Quản lý giỏ nhu cầu | app.carts, app.cart_items; product_listings | Giỏ theo tài khoản, lưu database; số lượng nhu cầu 1–99, không giữ hàng. listing_key là mã logic tới tin đăng. | Đã có; món hết hàng, chưa có giá hoặc tin đã rời catalog vẫn giữ, nằm ở mục “Sản phẩm không khả dụng” cuối giỏ (làm mờ, không tính vào tổng, xóa được), có hàng lại thì tự mua được lại. |
| Xem lịch sử đã xem và lịch sử đề xuất | app.events, recommendation_requests, recommendation_results | Lịch sử theo user_id từ phiên xác thực; không xóa sau khi gửi nhóm dữ liệu. | Trang cá nhân hiện các sự kiện gần nhất và 100 yêu cầu đề xuất gần nhất. |
| Xem lại và tiếp tục hội thoại | app.chat_conversations, chat_messages, chat_message_products | Chỉ tài khoản sở hữu xem/tiếp tục; giữ thứ tự tin nhắn. | Đã có lịch sử (100 hội thoại gần nhất) và tiếp tục hội thoại. |
| Cập nhật hồ sơ và tùy chọn theo dõi hành vi | app.users.full_name, email, phone, password_hash, tracking_opt_out; app.verification_codes | Cập nhật hồ sơ/tùy chọn; đổi email, số điện thoại và mật khẩu cần mật khẩu hiện tại; email/số mới chỉ lưu khi nhập đúng mã gửi tới địa chỉ mới; không cho người dùng tự đổi role. | Đã có họ tên, tạm dừng ghi nhận, đổi email (không trùng tài khoản khác, khóa ở hai tài khoản thử), thêm/đổi số điện thoại và đổi mật khẩu (8–72 ký tự, nhập lại để xác nhận). |
| Chat tư vấn sản phẩm | app.chat_conversations, chat_messages | Lưu nội dung USER/ASSISTANT, model và thứ tự. | Trả lời theo kịch bản sample-script-v1, gợi ý sản phẩm thật từ catalog; chưa dùng AI. |
| Xem thẻ sản phẩm trong câu trả lời | app.chat_message_products; public.products | Quan hệ N–N có position; chỉ gắn thẻ cho tin ASSISTANT; bỏ mã sản phẩm không còn trong catalog. | Đã có tối đa 3 thẻ từ provider mẫu. |
| Xem thống kê hoạt động website | app.events, users, recommendation_requests; public.products | Tổng hợp dữ liệu hiện có, không cần bảng dashboard; click không chứng minh doanh thu. | Đã có 5 số đếm cơ bản; chưa có báo cáo phân tích chi tiết. |
| Quản lý tài khoản và phân quyền | app.users.role, users.status | ADMIN quản lý CUSTOMER/ADMIN; không tự khóa/hạ quyền mình, luôn còn ít nhất một admin; không có SELLER. | Đã có; danh sách 200 tài khoản mới nhất. |
| Kiểm tra dữ liệu đã đồng bộ và thời điểm cập nhật giá | public.retailers, product_listings, product_listing_snapshots | Mỗi nhà bán: số tin đăng, lần ghi nhận giá gần nhất (observed_at), lần pipeline thấy tin gần nhất (last_seen_at). Sửa dữ liệu nguồn thuộc nhóm dữ liệu. | Đã có trên dữ liệu thật; chưa có cảnh báo chất lượng. |
| Đọc catalog và giá do pipeline công bố | các bảng public (categories, products, product_groups, product_listings, product_listing_snapshots, product_specifications, retailers) | Pipeline của nhóm dữ liệu crawl 6 nguồn → Gold → ghi thẳng các bảng public; web chỉ đọc, không có bước đồng bộ vào schema riêng. | Đã chạy: 26.299 sản phẩm/tin đăng; giá mới nhất ghi nhận 01/11 (FPT Shop 20/10). Khóa đổi sau mỗi lần nạp lại. Từ 24/11 trên Neon, Gold ghi vào `serving-db` cho nhóm AI; catalog của web là bản chép ngày 24/11. |

## Ánh xạ ERD Chen sang bảng

ERD có **14 thực thể và 20 quan hệ** (thêm quan hệ đệ quy danh mục cha; HỒ SƠ SỞ THÍCH là thực thể yếu qua CÓ HỒ SƠ, YÊU THÍCH nối NGƯỜI DÙNG và SẢN PHẨM). Schema vẽ **19 bảng, 18 FK và 7 mã logic** (nét đứt, có cả trên sheet tổng quan): 7 bảng catalog `public` (chỉ các cột web dùng) với 7 FK do pipeline quản lý, 12 bảng `app` với 11 FK (8 trong V1, `verification_codes.user_id` trong V6, `explicit_profiles.user_id` trong V7, `favorites.user_id` trong V8). 7 tham chiếu từ app tới catalog là mã logic dạng chữ, không có FK vì pipeline cấp lại khóa khi nạp lại.

| Thực thể Chen | Bảng |
| --- | --- |
| DANH MỤC | public.categories (danh mục cha: parent_category_key) |
| SẢN PHẨM, thuộc tính đa trị “thông số” | public.products, public.product_specifications |
| NHÓM MODEL | public.product_groups (web chỉ dùng product_group_key) |
| TIN ĐĂNG (chào bán) | public.product_listings |
| NHÀ BÁN | public.retailers |
| QUAN SÁT GIÁ (thực thể yếu) | public.product_listing_snapshots |
| NGƯỜI DÙNG, GIỎ NHU CẦU, SỰ KIỆN, YÊU CẦU ĐỀ XUẤT, HỘI THOẠI, TIN NHẮN | app.users, carts, events, recommendation_requests, chat_conversations, chat_messages |
| MÃ XÁC THỰC (NGƯỜI DÙNG — NHẬN MÃ — MÃ XÁC THỰC, 1–N) | app.verification_codes (FK user_id, xóa theo tài khoản) |

Ba quan hệ N–N có thuộc tính sinh thêm bảng liên kết:

| Quan hệ Chen | Bảng liên kết | Khóa chính |
| --- | --- | --- |
| GIỎ NHU CẦU — CHỨA — TIN ĐĂNG | app.cart_items | (cart_id, listing_key) |
| YÊU CẦU ĐỀ XUẤT — ĐỀ XUẤT — TIN ĐĂNG | app.recommendation_results | (request_id, listing_key) |
| TIN NHẮN — NHẮC ĐẾN — SẢN PHẨM | app.chat_message_products | (message_id, product_key) |

QUAN SÁT GIÁ là thực thể yếu: hai khóa bộ phận date_key và crawl_batch_key phân biệt lần quan sát trong một tin đăng; khóa duy nhất đầy đủ là (listing_key, date_key, crawl_batch_key), bảng có thêm khóa thay thế listing_observation_key. Các quan hệ 1–N ánh xạ FK vào phía N; một người có tối đa một giỏ dùng carts.user_id NOT NULL UNIQUE. Khách chưa đăng ký không có dòng users bắt buộc; events và recommendation_requests cho phép user_id NULL.

[ERD Chen](diagrams/erd-chen-final.drawio) · [Schema](diagrams/schema-decimal.drawio) · `python3 scripts/check-schema.py` kiểm tra sơ đồ schema khớp V1, V6, V7, V8 và bản sao catalog, đủ 7 mã logic trên tổng quan. Đề xuất chọn bằng bộ lọc (FALLBACK, personalized=false), chat trả lời theo kịch bản; AI, cá nhân hóa và gửi sự kiện cho nhóm dữ liệu chưa triển khai.
