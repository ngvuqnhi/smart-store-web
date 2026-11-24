# Rà soát use case, ERD Chen và schema

Cập nhật ngày **24/11/2026** theo code và catalog thật (chuyển từ Supabase sang Neon, database `web_app`, ngày 24/11). Các mục ký pháp/quy tắc bên dưới mô tả thiết kế; mức triển khai của từng chức năng nằm trong [bảng 25 use case](diagram-data-mapping.md).

Use case chốt ngày **03/11/2026**; ERD Chen và schema vẽ lần đầu **04/11/2026** với catalog riêng của web (schema `serving`: sản phẩm → biến thể → chào bán). Từ 13/11 web chuyển sang đọc thẳng các bảng `public` do pipeline của nhóm dữ liệu ghi (dữ liệu thật từ 20/11), nên ngày **23/11/2026** ERD và schema được vẽ lại theo mô hình thật: **một sản phẩm cho mỗi trang nhà bán, cùng model gom bằng `product_group_key`, tin đăng là chào bán, snapshot là quan sát giá**. Rule nghiệp vụ giữ nguyên: dữ liệu sản phẩm/giá lấy từ website nhà bán qua crawler và pipeline; nhà bán không tự điều chỉnh giá trên Smart Store.

Phạm vi bản vẽ là **hệ thống hoàn thiện của đồ án**, không phải khẳng định mọi chức năng đã chạy. **Catalog, so sánh giá, giỏ, tài khoản, quản trị chạy trên dữ liệu thật; AI đề xuất/chat, cá nhân hóa và gửi sự kiện cho nhóm dữ liệu còn chờ.**

Bộ hiện hành gồm `erd-chen-final.drawio`, `schema-decimal.drawio`, `use-case-final.drawio` trong `docs/diagrams/`. Mỗi loại chỉ giữ một file hiện hành. Sheet 1 luôn là tổng quan đầy đủ, các sheet sau là chi tiết.

## 1. Ba bản vẽ hiện hành

| File | Sheet 1: tổng quan đầy đủ | Các sheet chi tiết |
| --- | --- | --- |
| [Use case](diagrams/use-case-final.drawio) | 25 use case, 5 actor; 40 association trực tiếp, 4 extend | 02 Khám phá và chức năng dùng chung; 03 Tài khoản và chức năng cá nhân; 04 Quản trị; 05 Tích hợp AI và DE |
| [ERD Chen](diagrams/erd-chen-final.drawio) | 12 thực thể, 17 quan hệ, thuộc tính nghiệp vụ | 02 Catalog và giá; 03 Tài khoản, giỏ và hành vi; 04 Đề xuất và cá nhân hóa; 05 Hội thoại và thẻ |
| [Schema quan hệ](diagrams/schema-decimal.drawio) | 16 bảng (7 catalog `public`, 9 `app`), 15 FK | 02 Catalog đọc từ pipeline; 03 Tài khoản, giỏ và hành vi; 04 Yêu cầu và kết quả đề xuất; 05 Hội thoại và thẻ; 06 Khóa, ràng buộc và phạm vi |

Cả ba file bắt đầu bằng **sheet 01 tổng quan**, có toàn bộ mô hình và đường liên kết. Trên tổng quan, mỗi bảng/thực thể chỉ xuất hiện một lần. Các đối tượng ghi “tham chiếu” ở trang chi tiết là cùng đối tượng, không phải bảng mới. Schema chỉ vẽ các cột catalog mà web đọc (bảng đầy đủ do pipeline quản lý); bảng `app` vẽ đủ mọi cột như V1.

Ảnh xem trước: [Use case](diagrams/previews/use-case-final.png) · [ERD Chen](diagrams/previews/erd-chen-final.png) · [Schema](diagrams/previews/schema-decimal.png).

### Thay đổi ngày 23/11

- Schema: bỏ 6 bảng `serving` (catalog cũ, vẫn do V1 tạo nhưng trống và không dùng), thêm 7 bảng catalog `public` web đọc: categories, product_groups, products, product_specifications, product_listings, product_listing_snapshots, retailers. Kiểu cột theo catalog thật (Supabase, nay chép nguyên sang Neon).
- Bảng `app` vẽ theo V1: mã catalog là chữ (`listing_key`, `product_key`, `category_key`), không có FK sang catalog; trên sheet 03–05 vẽ bằng nét đứt.
- ERD: BIẾN THỂ → NHÓM MODEL (quan hệ GOM MODEL), CHÀO BÁN → TIN ĐĂNG (quan hệ ĐĂNG BÁN với SẢN PHẨM), NHÀ CUNG CẤP → NHÀ BÁN, LỊCH SỬ GIÁ → QUAN SÁT GIÁ; thêm thuộc tính đa trị “thông số” và quan hệ đệ quy danh mục cha.
- Use case: “So sánh giá cùng biến thể” → “cùng model”; “Đồng bộ … vào Serving DB” → “Ghi catalog và giá từ Gold vào database” (23/11 ghi “vào Supabase”, đổi tên ngày 24/11 khi chuyển sang Neon).

## 2. Phạm vi và quyền

- Website tìm kiếm, so sánh, đề xuất và chuyển sang trang nhà bán để mua; không xử lý đơn hàng, thanh toán, vận chuyển.
- Catalog/giá/tình trạng còn hàng do pipeline thu thập, chuẩn hóa và ghi vào database dùng chung (Supabase tới 24/11); web đọc trực tiếp. Trên Neon, pipeline Gold hiện ghi vào `serving-db` của nhóm AI, catalog của web là bản chép ngày 24/11 cho tới khi nhóm chốt cách cập nhật. Giá mới xuất hiện sau lần crawl tiếp theo (dữ liệu hiện có: giá mới nhất 01/11, FPT Shop 20/10); chưa chốt tần suất nên không gọi là realtime.
- Không có tài khoản nhà bán, màn hình sửa giá hoặc bước Admin duyệt giá. Nhà bán là thực thể dữ liệu để xác định nguồn giá và link mua.
- Mỗi cấu hình là một sản phẩm riêng như pipeline tạo; so sánh giá các tin đăng cùng model (cùng `product_group_key`).
- Giỏ, sự kiện, lịch sử đề xuất và hội thoại lưu database; lịch sử giá đọc từ snapshot của pipeline. Dữ liệu cá nhân khôi phục theo tài khoản đăng nhập.

| Vai trò trong use case | Phạm vi thiết kế |
| --- | --- |
| Khách chưa đăng ký | Xem danh sách, tìm kiếm, lọc, sắp xếp, xem chi tiết/nhà cung cấp/lịch sử giá, so sánh, nhận đề xuất, mở link mua và đăng ký |
| Người dùng đã đăng ký | Dùng cùng các use case công khai; đăng nhập/đăng xuất; giỏ, chat/thẻ sản phẩm, lịch sử, hồ sơ và cá nhân hóa sau khi đăng nhập |
| Quản trị viên | Association trực tiếp tới đăng nhập, đăng xuất, thống kê, quản lý tài khoản/phân quyền, kiểm tra catalog và độ mới của giá |
| Dịch vụ AI / Đề xuất | Tạo đề xuất theo nhu cầu, cá nhân hóa và trả lời chat |
| Hệ thống DE / Pipeline Gold | Ghi catalog/giá vào các bảng `public` của database dùng chung và nhận sự kiện hành vi |

Nhà cung cấp **không phải actor** của Smart Store. Sáu nguồn: **FPT Shop, CellphoneS, Phong Vũ, Thuận Computer, Hoàng Hà Mobile, Phúc Anh**; người dùng được chuyển tới link sản phẩm của nguồn tương ứng. Không có vai trò, tài khoản hay association nhà cung cấp trong use case.

Hai actor khách hàng phân biệt việc **đã có tài khoản**. Người dùng đã đăng ký nhưng chưa đăng nhập vẫn có quyền công khai; dữ liệu cá nhân chỉ truy cập khi có phiên hợp lệ. Một người có thể đóng nhiều vai trò: Admin sử dụng chức năng khách hàng dưới actor Người dùng đã đăng ký.

Quyền Admin **giám sát dữ liệu** giữ ranh giới pipeline ghi/web đọc. Dữ liệu nguồn sai, ghép model sai hoặc thiếu ảnh/mô tả được báo cho nhóm dữ liệu xử lý ([gold-data-requirements.md](gold-data-requirements.md)); web chỉ lọc khi hiển thị (bỏ câu quảng cáo trong mô tả, bỏ logo/banner dùng làm ảnh, gộp tin trùng tên của cùng nhà bán).

Tài khoản chỉ có CUSTOMER/ADMIN; tự đăng ký là CUSTOMER. Không có giỏ ẩn danh. Rating chưa có nguồn thống nhất nên chưa đưa vào mô hình.

## 3. Quyền ghi và luồng dữ liệu

```text
Website nhà bán → Crawler → Lakehouse / Gold → Pipeline → public.* (web_app)
                                                              ↓ chỉ đọc
                                                       Smart Store Web
                                                              ↓ ghi
                                                            app.*

Smart Store Web → mở product_url → Website nhà bán để mua
app.events → (chưa có worker) → hệ thống DE
```

- Pipeline là bên ghi các bảng `public`: categories, product_groups, products, product_specifications, product_listings, product_listing_snapshots, retailers. Web không ghi gì vào `public`.
- Web ghi `app`: tài khoản, giỏ, sự kiện, yêu cầu/kết quả đề xuất, hội thoại (Flyway `db/migration`).
- Mỗi lần crawl thêm một snapshot (UQ `listing_key, date_key, crawl_batch_key`). Web lấy snapshot `is_current`, nếu không có thì snapshot có `observed_at` mới nhất. `is_active`/`is_current` là cờ chất lượng Gold, không phải trạng thái bán.
- Thời điểm crawl (`observed_at`) không khẳng định lúc nhà bán thực sự đổi giá.
- Khóa catalog đổi sau mỗi lần nạp lại, nên `app` giữ mã logic dạng chữ, không FK; tin đăng không còn trong catalog được bỏ khỏi giỏ khi xem.

Ví dụ: giá cũ là 20 triệu, website nhà bán đổi thành 19 triệu. Sau lần crawl kế tiếp, pipeline ghi snapshot mới; Smart Store hiển thị 19 triệu và lịch sử giá có thêm mốc. Không có bước gửi đề nghị hay Admin chấp thuận.

## 4. Các phần đã thay thế

| Thiết kế trước | Thiết kế hiện hành |
| --- | --- |
| Role SUPPLIER, đề nghị đổi giá/hồ sơ, quy trình duyệt | Chỉ CUSTOMER/ADMIN; catalog chỉ do pipeline ghi (thay từ 03–04/11) |
| Catalog riêng `serving` do pipeline upsert vào | Web đọc thẳng các bảng `public` của pipeline (từ 13/11); `serving` trống, chưa xóa |
| Sản phẩm → biến thể (`variant_key`, `specs`) → chào bán | Một sản phẩm cho mỗi trang nhà bán; NHÓM MODEL (`product_group_key`) gom cùng model; thông số ở `product_specifications` |
| `offers` (UQ biến thể–nhà cung cấp), `availability` lưu sẵn | `product_listings` (tin đăng); tình trạng suy ra từ `stock_status`, `stock_quantity`, `is_pre_order` của snapshot |
| `price_history` (PK offer_id, recorded_at) | `product_listing_snapshots` (quan sát theo lần crawl) |
| `suppliers` có website/logo/địa điểm | `retailers` (mã nhà bán, `is_active`); tên hiển thị và website do web ánh xạ |
| ID chuỗi/UUID ổn định do Gold cấp | Khóa bigint do pipeline cấp, đổi sau mỗi lần nạp lại; web không viết cứng khóa |
| Admin sửa catalog/giá | Admin giám sát; nhóm dữ liệu xử lý nguồn và chuẩn hóa |

## 5. Đối chiếu ba mô hình

| Chức năng | Thực thể/quan hệ Chen | Bảng |
| --- | --- | --- |
| Danh sách, tìm kiếm, lọc, chi tiết | DANH MỤC, SẢN PHẨM (thông số), PHÂN LOẠI | public.categories, products, product_specifications |
| So sánh giá cùng model | NHÓM MODEL, GOM MODEL, TIN ĐĂNG, ĐĂNG BÁN | public.product_groups, products.product_group_key, product_listings |
| Thông tin nhà bán, mở trang mua | NHÀ BÁN, CUNG CẤP | public.retailers, product_listings.product_url |
| Giá, tình trạng, lịch sử giá | QUAN SÁT GIÁ, CÓ LỊCH SỬ | public.product_listing_snapshots |
| Đăng nhập/quản lý tài khoản | NGƯỜI DÙNG | app.users |
| Giỏ nhu cầu | GIỎ NHU CẦU, CHỨA | app.carts, app.cart_items |
| Lịch sử xem/click, gửi DE | SỰ KIỆN, PHÁT SINH, NHẮC SẢN PHẨM, NHẮC TIN ĐĂNG | app.events |
| Gợi ý chung/cá nhân, xem lại | YÊU CẦU ĐỀ XUẤT, ĐỀ XUẤT, LỌC DANH MỤC | app.recommendation_requests, recommendation_results |
| Chat và thẻ sản phẩm | HỘI THOẠI, TIN NHẮN, NHẮC ĐẾN | app.chat_conversations, chat_messages, chat_message_products |
| Dashboard/giám sát | Truy vấn dữ liệu đã có | Không cần thêm bảng dashboard |

Chen có 12 thực thể, schema có 16 bảng: thuộc tính đa trị “thông số” thành `product_specifications`, và ba quan hệ N–N có thuộc tính thành bảng liên kết:

- CHỨA → `cart_items`, PK `(cart_id, listing_key)`.
- ĐỀ XUẤT → `recommendation_results`, PK `(request_id, listing_key)`, UQ `(request_id, position)`.
- NHẮC ĐẾN → `chat_message_products`, PK `(message_id, product_key)`, UQ `(message_id, position)`.

## 6. Ký pháp và ràng buộc cần giữ

Use case mô tả mục tiêu của actor, không phải sơ đồ thứ tự màn hình. Bố cục đặt chức năng công khai giữa hai actor khách hàng; chức năng cá nhân, quản trị và tích hợp thành các vùng riêng. Giữ 25 use case và 5 actor duy nhất trên sheet tổng quan; không nhân đôi đối tượng để làm sơ đồ có vẻ đơn giản hơn.

Khung chữ nhật ranh giới hệ thống là trợ giúp trực quan tùy chọn, nên bản này dùng tiêu đề **Smart Store Web** để xác định subject. Mọi use case là chức năng của Smart Store Web; actor AI và DE là bên ngoài. Xem [IBM — System boundary](https://www.ibm.com/docs/en/dma?topic=diagrams-defining-boundaries-system).

Association là đường liền không mũi tên, nối trực tiếp actor–use case. **Không có extend/include giữa actor và use case, cũng không có đường actor–actor.** Trên tổng quan, mỗi chức năng dùng chung là một ellipse duy nhất.

**Không nối Đăng ký → Đăng nhập hoặc Đăng xuất bằng extend.** Đăng ký hoàn thành khi tạo tài khoản; sau đó người dùng có thể đăng nhập. Thứ tự sử dụng không tự tạo quan hệ extend.

| Use case | Actor trực tiếp | Tiền điều kiện |
| --- | --- | --- |
| Đăng ký tài khoản | Khách chưa đăng ký | Chưa có tài khoản cho email đó; không cho tự chọn ADMIN |
| Đăng nhập | Người dùng đã đăng ký, Quản trị viên | Tài khoản tồn tại và ACTIVE; chưa có phiên hợp lệ |
| Đăng xuất | Người dùng đã đăng ký, Quản trị viên | Có phiên đăng nhập |
| Giỏ, lịch sử, hồ sơ, chat/thẻ sản phẩm | Người dùng đã đăng ký | Có phiên; chỉ truy cập dữ liệu của chính tài khoản |
| Cá nhân hóa đề xuất | Người dùng đã đăng ký, AI | Có phiên, cho phép cá nhân hóa và đủ dữ liệu phù hợp; hiện chưa triển khai |
| Thống kê, quản lý tài khoản, kiểm tra dữ liệu | Quản trị viên | Có phiên, ACTIVE, role ADMIN |

`extend` đi **từ use case bổ sung về use case cơ sở**, dùng đường nét đứt và đầu mũi tên mở. Use case cơ sở vẫn hoàn thành được khi phần bổ sung không chạy. Xem [IBM — Extend relationships](https://www.ibm.com/docs/en/dma?topic=diagrams-extend-relationships) và [IBM — Extension points](https://www.ibm.com/docs/en/dma?topic=diagrams-extension-points).

| Use case mở rộng → cơ sở | Điểm mở rộng trong cơ sở | Điều kiện |
| --- | --- | --- |
| Lọc sản phẩm → Xem danh sách sản phẩm | Điều chỉnh kết quả | Người dùng chọn bộ lọc |
| Sắp xếp sản phẩm → Xem danh sách sản phẩm | Điều chỉnh kết quả | Người dùng chọn cách sắp xếp |
| Cá nhân hóa đề xuất → Nhận đề xuất sản phẩm và nhà cung cấp | Xếp hạng kết quả | Có phiên, cho phép cá nhân hóa và đủ dữ liệu; nếu không vẫn có đề xuất theo nhu cầu/ngân sách |
| Xem thẻ sản phẩm trong câu trả lời → Chat tư vấn sản phẩm | Hiển thị câu trả lời | AI trả mã sản phẩm hợp lệ; không có thẻ thì chat vẫn hoàn thành |

Tracking là xử lý có điều kiện, không include bắt buộc từ mọi thao tác. Use case ghi catalog không khẳng định phải có HTTP endpoint ingest; pipeline ghi thẳng database. DB không phải actor; crawler/Gold thuộc DE.

Chen dùng min–max: `(0,N)` cạnh thực thể là số lần mỗi bản thể tham gia quan hệ; không đọc đảo đầu như chân quạ. Không lặp FK dưới dạng thuộc tính khi quan hệ đã thể hiện thông tin. QUAN SÁT GIÁ là thực thể yếu, CÓ LỊCH SỬ là quan hệ định danh; `crawl_batch_key` (cùng `date_key`) là khóa bộ phận, khóa duy nhất đầy đủ `(listing_key, date_key, crawl_batch_key)`.

Schema: PK = khóa chính, FK = khóa ngoại, UQ = duy nhất, NN = không được NULL, NULL = cho phép chưa có giá trị; nét đứt là mã logic không có FK. NULL khác chuỗi rỗng và khác số 0. Các ràng buộc chính:

- Catalog: giá 0 hoặc NULL là chưa có giá; còn hàng khi `stock_status = REPORTED` và số lượng > 0, hết hàng khi = 0, đặt trước khi `is_pre_order`, còn lại chưa rõ. Chỉ gợi ý mua tin đăng có giá và còn hàng của nhà bán đang hiển thị.
- `app`: tiền `NUMERIC(19,2)`, `price_snapshot` > 0, `max_budget` ≥ 0; quantity giỏ là nhu cầu 1–99, không giữ tồn kho.
- Một người có 0..1 giỏ; giỏ thuộc đúng một người: `carts.user_id` là FK NN UQ.
- Events có thể thiếu user. Retry giữ UUID; `synced_at` không đồng nghĩa được xóa lịch sử. Click không chứng minh đã mua hàng.
- Tracking opt-out dừng sự kiện tùy chọn và việc dùng chúng để cá nhân hóa; giỏ/chat chủ động lưu vẫn là dữ liệu chức năng.
- Yêu cầu đề xuất lưu `needs_text`, `preferences` (JSON object) và `personalized` tại thời điểm yêu cầu. Có thể có 0 kết quả; score NULL khi fallback; SQL có CHECK score 0–100 khi khác NULL.
- Thứ tự tin nhắn duy nhất trong hội thoại. Chỉ tin ASSISTANT có thẻ; kiểm tra mã AI trả, không tạo catalog từ câu trả lời AI.

Căn cứ ký pháp: [OMG UML 2.5.1, chương 18](https://www.omg.org/spec/UML/2.5.1/PDF), [bài giảng ER của CMU](https://www.cs.cmu.edu/~christos/courses/dbms.S13/slides/02ERdiagrams.pdf), [PostgreSQL — Constraints](https://www.postgresql.org/docs/current/ddl-constraints.html).

## 7. Còn cần chốt với nhóm dữ liệu và AI

1. Khóa ổn định giữa các lần nạp lại, chất lượng gom model (`product_group_key`), tình trạng máy trưng bày/demo và ảnh/mô tả đúng sản phẩm — chi tiết ở [gold-data-requirements.md](gold-data-requirements.md).
2. Lịch crawl, xử lý dữ liệu cũ (FPT Shop từ 20/10), thiếu giá và ngừng bán.
3. AI trả mã tin đăng (`listing_key`) cho xếp hạng mua và mã sản phẩm (`product_key`) cho thẻ chat; thang điểm, model_version, timeout và fallback.
4. Thời hạn lưu events/chat/gợi ý; giao thức gửi sự kiện cho nhóm dữ liệu, chống trùng và xác nhận tiếp nhận.

## 8. Kiểm tra

- `python3 scripts/check-schema.py`: 9 bảng `app` khớp V1 (cột, kiểu, NN/NULL, FK), 7 bảng catalog khớp bản sao `public` của dev, 15 FK trên sheet tổng quan, mọi sheet nhất quán với tổng quan, nét đứt chỉ nối mã logic cùng tên cột. Chạy trong CI.
- Bản vẽ được sinh lại bằng script và xuất bằng draw.io để kiểm tra trực quan (không đè đường lên bảng/thực thể); ảnh xem trước trong `docs/diagrams/previews/`.
- Kiểm thử ngày 23/11: 90 kiểm thử Java (PostgreSQL thật, gồm luật kiến trúc MVC) và 57 kiểm thử JavaScript đạt. Kiểm tra trên dữ liệu Supabase thật: 695 lượt gọi trang/API không lỗi; đi 31 bước như khách hàng và admin trên Chrome không có lỗi JavaScript. Ngày 24/11 sau khi chuyển sang Neon: 91 kiểm thử Java đạt; trên `web_app`, các trang catalog, đăng nhập khách/admin, thêm/xóa giỏ, thống kê và độ mới nguồn chạy đúng.
