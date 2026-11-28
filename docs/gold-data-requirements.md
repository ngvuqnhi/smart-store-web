# Hợp đồng dữ liệu cần chốt với Gold

> **Tình trạng 23/11/2026:** mục 1–2 là đề xuất ban đầu ngày 05/11 (pipeline ghi vào schema `serving` của web). Thực tế web đọc thẳng các bảng `public` do pipeline ghi, theo [database.md](database.md); các điểm còn mở với dữ liệu thật nằm ở mục 3 (có ghi ngày).

Đối chiếu backend, SQL và trao đổi đã cung cấp ngày **05/11/2026**. Đây là yêu cầu tích hợp của web để thống nhất với phía DE/AI, **chưa phải hợp đồng Gold đã được hai bên xác nhận**. Web hiện chạy PostgreSQL với seed dev/test; chưa có adapter/job nhận Gold, worker gửi DE hoặc kết nối AI thật.

## 1. Ranh giới và nguồn dữ liệu

Thiết kế đích: pipeline chuẩn hóa Gold rồi upsert vào schema `serving`; web chỉ đọc catalog. Schema `app` chứa tài khoản, giỏ, sự kiện, yêu cầu/kết quả đề xuất và hội thoại do web sinh ra. Events dự kiến được gửi sang DE sau khi chốt giao thức. Hiện repo dùng PostgreSQL qua JDBC; từ 20/11 web đọc catalog thật trên database dùng chung (Supabase, chuyển sang Neon database `web_app` ngày 24/11), xem mục 3b.

Bộ mẫu có **FPT Shop, CellphoneS, PhongVũ, Thuận Computer, Hoàng Hà Mobile, Phúc Anh**. **Đã xác nhận NVT chính là Thuận Computer.** Web giữ supplier_id `nvt` và hiển thị Thuận Computer; khi tích hợp, ánh xạ retailer Thuận Computer của Gold vào mã này, không tạo nguồn thứ bảy. Không coi tên nguồn trong fixture là bằng chứng crawler đang lấy được dữ liệu thật. Nhà cung cấp là dữ liệu, không có tài khoản SELLER, sửa giá hoặc chờ Admin duyệt.

## 2. Dữ liệu cần ánh xạ vào serving

Các trường dưới đây dùng tên cột của web. DDL đầy đủ, default và ràng buộc ở [V1__init_schema.sql](../src/main/resources/db/migration/V1__init_schema.sql); “cho phép thiếu” nghĩa là có thể NULL, không phải bỏ toàn bộ nhóm dữ liệu.

| Bảng | Khóa và dữ liệu chính cần cung cấp | Cho phép thiếu | Chức năng hiện có |
| --- | --- | --- | --- |
| `categories` | id ổn định, name; thống nhất sort_order/active/updated_at | description, icon_url | Danh mục, bộ lọc; UI hiện dùng SVG nội bộ, chưa dùng icon_url |
| `suppliers` | id ổn định, name, website; active/updated_at | logo_url, location | Thông tin nguồn, so sánh chào bán |
| `products` | id chuẩn hóa, category_id, name; active/updated_at | brand, description, image_url | Mẫu sản phẩm; không chứa giá hoặc cấu hình riêng của nhà bán |
| `product_variants` | id UUID ổn định, product_id, variant_key, name, specs JSON object; active/updated_at | image_url | Chọn và so sánh đúng cấu hình; specs có thể `{}` nhưng khi đó không đủ thông tin lọc cấu hình |
| `offers` | id UUID ổn định, variant_id, supplier_id, availability, source_url HTTPS, crawled_at; active/updated_at | price, original_price | Giá hiện hành, giỏ, chuyển trang nguồn; thiếu giá hoặc không xác nhận còn hàng thì không dùng làm kết quả mua hợp lệ |
| `price_history` | offer_id, recorded_at, availability | price | Xem danh sách mốc giá/tình trạng; chưa có biểu đồ hoặc đánh giá “giá đang tốt” |

Mỗi cặp `(variant_id, supplier_id)` chỉ có một offer hiện hành; chưa mô hình hóa chi nhánh, combo hoặc giá thành viên. Phạm vi chỉ gồm hàng mới. Lịch sử giá đã nằm trong phạm vi web; cần chốt cách xuất/nạp lịch sử từ Gold, không chỉ chuyển giá hiện tại.

Không yêu cầu đưa rating/review_count hoặc số lượng tồn kho vào schema hiện tại. Gold có thể giữ các thông tin đó cho mục đích khác. Web chưa có sắp xếp theo đánh giá. `score` thuộc kết quả đề xuất ở `app.recommendation_results`, không thuộc `serving.offers`; hiện luôn NULL. Điểm AI, model và vector store là hợp đồng tích hợp riêng, chưa xác nhận dịch vụ đang hoạt động.

## 3. Các điểm cần chốt trước khi viết adapter

1. **Định danh sản phẩm và biến thể giữa nguồn.** Retailer chỉ phân biệt nhà bán, chưa cho biết hai listing có cùng model/cấu hình. Cần khóa chuẩn hóa hoặc bảng ánh xạ listing → product_id/variant_id. Ví dụ cùng model RAM 16GB/SSD 512GB ở hai nguồn phải về cùng variant; model hoặc cấu hình khác phải tách. Không cần thêm fact chỉ để so sánh nếu dữ liệu hiện có đã đủ định danh và giá.
2. **ID ổn định.** Chốt bên cấp/duy trì category/product/supplier IDs và UUID variant/offer, khóa tự nhiên dùng upsert và cách giữ mapping qua các lần chạy. PK của từng dòng Gold chưa tự bảo đảm ID không đổi sau reload. Giỏ/lịch sử web tham chiếu các ID này nên không xóa rồi nạp lại; ngừng bán dùng active=false.
3. **Tồn kho và dữ liệu thiếu.** Web dùng IN_STOCK/LOW_STOCK/OUT_OF_STOCK/UNKNOWN, không dùng stock_quantity. Cần chốt cách ánh xạ từ số lượng hoặc trạng thái crawl. Thiếu số lượng không được suy ra bằng 0 hay hết hàng; ngưỡng LOW_STOCK cũng cần quy định. Mất dữ liệu do lỗi crawl khác với xác nhận ngừng bán.
4. **Thông số cấu hình.** Web hiện lưu JSONB ở product_variants.specs; chưa có cột CPU/RAM/dung lượng riêng. Provider mẫu nhận preferences brand/ram/storage, so chuỗi không phân biệt hoa thường; `16GB` và `16 GB` chưa tự được coi là giống nhau. Cần chuẩn hóa tên thuộc tính, đơn vị, variant_key và quy tắc ghép cấu hình trước đồng bộ.
5. **Tiền.** Web đã chốt VND, NUMERIC(19,2) ↔ Java BigDecimal; Gold được mô tả dùng DECIMAL(18,4). Cần thống nhất chuyển đổi/làm tròn và kiểm tra dữ liệu trước ghi. Giá đã biết phải > 0; chưa biết dùng NULL; giá gốc nếu có phải dương và không thấp hơn giá bán đã biết. Không tự suy diễn 0 là giá hợp lệ.
6. **Thời gian và cập nhật.** Chốt nhịp đồng bộ, múi giờ, crawled_at (lúc quan sát), updated_at (lúc áp dụng), recorded_at (mốc lịch sử). Thiết kế web yêu cầu bỏ quan sát cũ đến muộn, upsert offer và ghi lịch sử khi giá/tình trạng đổi trong cùng transaction. Quy tắc này chưa có job thực thi. Nếu giá không đổi vẫn cần cách xác nhận độ mới/tình trạng; không coi timestamp MAX của nguồn trên dashboard là tất cả offer đều mới.
7. **Events và đề xuất.** Chốt source_event_id bằng UUID gốc từ web và chống trùng khi retry; PK dimension không thay thế khóa chống trùng sự kiện. Thống nhất ánh xạ product/offer IDs, request_id và khóa kết quả `(request_id, offer_id)` nếu DE nhận dữ liệu đề xuất. Hiện chưa có luồng xuất kết quả đề xuất hoặc xác nhận ingest/worker cập nhật synced_at.

## 3b. Giả định web đang dùng với dữ liệu thật của pipeline (cập nhật 21/11/2026, dữ liệu chép nguyên từ Supabase sang Neon ngày 24/11, cần xác nhận)

Web đọc trực tiếp các bảng `public` của pipeline. Các quy đổi dưới đây nằm ở một chỗ (`CatalogRepository.PRICE`/`AVAILABILITY`, `ProductContent`) để sửa nhanh khi nhóm dữ liệu trả lời:

1. **Tình trạng hàng.** `stock_status` chỉ có `REPORTED`/`UNKNOWN`. Web coi `REPORTED` + `stock_quantity > 0` là còn hàng, `= 0` là hết hàng, còn lại là chưa rõ. Nếu pipeline ghi sẵn `IN_STOCK`/`LOW_STOCK`/`OUT_OF_STOCK`, web giữ nguyên; `LOW_STOCK` (sắp hết hàng) tính là còn hàng ở mọi nơi. Phong Vũ báo số lượng 0 cho khoảng 9.500 listing: cần xác nhận 0 nghĩa là hết hàng hay "không công bố số lượng".
2. **Giá 0.** `price = 0` hoặc `price_status = ZERO` (khoảng 4.400 listing) được coi là chưa có giá. `product_catalog_current.min_price` hiện tính cả giá 0, nên web tự tổng hợp giá từ bảng gốc.
3. **Danh mục.** Từ lần nạp 20/11, mọi sản phẩm đang bán đều có `category_key`; sản phẩm chưa có danh mục (nếu có) được gom vào "Chưa phân loại". `category_status` không còn là `active` mà là `CONFIGURED_UNVERIFIED` (52 danh mục cấu hình) và `UNKNOWN` (21 danh mục gốc của nhà bán, không có danh mục cha, như `laptop`, `computer_monitors`). Web hiện mọi danh mục trừ trạng thái `inactive`/`disabled`/`deleted`/`archived`, kể cả danh mục gốc có sản phẩm gắn thẳng vào. Tên tiếng Việt và icon lấy theo `category_code` (`common/CatalogLabels`). Hai bộ danh mục cùng tồn tại và có sản phẩm xếp nhầm (ví dụ bàn phím trong Laptop): cần pipeline ánh xạ danh mục gốc sang danh mục cấu hình.
4. **Thông số.** Hầu hết dòng `product_specifications` là trường kỹ thuật của trang gốc (`url_path`, `small_image`, `meta_title`...). Web chỉ hiện dòng có `attribute_key` và dòng thô có tên đọc được, bỏ giá trị là URL/JSON.
5. **Ghép sản phẩm giữa nhà bán.** Pipeline tạo một sản phẩm cho mỗi trang nhà bán (26.299 products = 26.299 listings) và gom cùng model bằng `product_group_key`. Theo hướng dẫn của nhóm dữ liệu (21/11), web so sánh giá theo nhóm này, nhưng chỉ giữa các tin cùng cấu hình (từ 25/11: tách khi RAM, ổ cứng hoặc CPU khác nhau; dữ liệu 24/11 có 2/346 nhóm lẫn cấu hình). Đề nghị pipeline không gom hai cấu hình khác nhau vào một `product_group_key`. Ngày 21/11: 146 nhóm có từ hai nhà bán đang bán; 9 nhóm có một nhà bán xuất hiện hai lần (gom nhầm nhiều model/cấu hình, ví dụ "HP EliteBook 6 G1i" 35 sản phẩm, ThinkPad T14s Gen 6 và Gen 7), web tạm tách theo mã máy đầy đủ trong tên và khôi phục được 10 model; pipeline nên gom theo mã máy đầy đủ; 64% sản phẩm đang bán chưa tách được thương hiệu/mã máy nên chưa được gom; thương hiệu chưa chuẩn hóa (EDRA và E-Dra). Ngày 23/11: Phong Vũ có 1.107 sản phẩm trùng tên tuyệt đối trong cùng nhà bán (máy trưng bày/demo, URL có "demo", giá khác nhau); web gộp thành một sản phẩm nhưng pipeline nên ghi rõ tình trạng máy (mới/trưng bày) thay vì chỉ để trong URL.
5b. **Nội dung và ảnh.** `description` của CellphoneS phần lớn là banner khuyến mãi đã hết hạn (Hoàng Hà/FPT Shop: câu SEO kèm giá cũ); ảnh của cả 195 tin FPT Shop là logo hoặc banner đầu trang (dữ liệu FPT Shop từ 20/10). Web đang lọc tạm; pipeline nên lấy đúng mô tả sản phẩm và ảnh sản phẩm.
6b. **`is_active`/`is_current` là cờ chất lượng, không phải trạng thái bán** (nhóm dữ liệu trả lời 22/11): `is_active = false` nghĩa là listing không có quan sát hiện hành (valid + VERIFIED + không xung đột + phân loại được) trong bản Gold công khai; phục vụ đối chiếu Silver → Gold và tách hiện tại khỏi lịch sử. Web không lọc theo cờ này; trạng thái bán lấy từ `stock_quantity`, `stock_status`, `is_pre_order` (và `condition`, hiện đều là New) của lần ghi nhận mới nhất. Sau thay đổi, web hiện 26.299 sản phẩm, gồm FPT Shop (crawl cuối 20/10) và Phong Vũ (8.501 listing).
7. **Khóa phải ổn định giữa các lần nạp.** Lần nạp 20/11 cấp lại toàn bộ khóa (ví dụ laptops 2 → 173, fptshop 5 → 17). Web lưu mã listing/sản phẩm/danh mục trong giỏ hàng, lịch sử đề xuất, hội thoại và sự kiện, nên mỗi lần đổi khóa các dữ liệu này mất liên kết (giỏ hàng tự bỏ món không còn và báo cho khách). Đề nghị pipeline upsert theo `gold_key` và đặt `is_active = false` thay vì xóa; tuyệt đối không reset bộ đếm khóa (`RESTART IDENTITY`), vì khóa cũ sẽ trỏ nhầm sang sản phẩm khác.
8. **Thông số để lọc đề xuất.** Bộ lọc RAM/ổ cứng đọc các thông số `Dung lượng RAM`, `Bộ nhớ RAM`, `RAM`, `laptop_ram`, `Ổ cứng`, `Dung lượng ổ cứng`, `Bộ nhớ trong`, `Dung lượng lưu trữ`. Chỉ khoảng một nửa laptop có thông số RAM, nên web khớp thêm theo tên sản phẩm.
9. **Cập nhật catalog trên Neon (24/11).** Pipeline Gold hiện đồng bộ vào `serving-db` (bảng `catalog_product`, `catalog_offer`, `catalog_attribute` cho nhóm AI), không ghi vào `web_app`. Catalog của web là bản chép từ Supabase ngày 24/11 (giá mới nhất 01/11). Cần chốt một trong hai: pipeline ghi thêm vào các bảng `public` của `web_app` như trên Supabase, hoặc web đọc `serving-db`; hướng sau cần `serving-db` có nhóm model (`product_group_key`), giá cho mọi tin đăng (hiện 5.675 offer, Phong Vũ và FPT Shop chưa có), lịch sử giá, bảng nhà bán, tên và cây danh mục, thông số đầy đủ.
6. **Tìm kiếm.** Web tìm không dấu trên chỉ mục trong bộ nhớ. Nếu muốn chuyển việc này vào database, cần extension `unaccent`/`pg_trgm` (Neon có sẵn nhưng chưa bật) và cột/index tìm kiếm trên bảng của pipeline.

## 4. Những gì đã được trả lời

Người dùng xác nhận ngày 05/11/2026: **NVT là Thuận Computer**. Đây là cùng một nguồn, không phải hai nhà cung cấp khác nhau.

Theo ảnh trao đổi được cung cấp, phía Gold:

- Phân biệt nguồn bằng retailer.
- Transfer giá khi có cập nhật và có giữ giá cũ.
- Có stock_quantity trong fact_product_listing, nhưng dữ liệu tồn kho không đầy đủ ở mọi nguồn.

Các trả lời này **chưa xác nhận** mã chung giữa nhà bán, độ ổn định ID, quy ước dữ liệu thiếu, chuyển lịch sử sang web, định dạng gói đồng bộ hay cơ chế chống trùng events. Không ghi các điểm đang hỏi thành quyết định đã chốt.

## 5. Mẫu bàn giao và bước tiếp theo

Nhận mẫu gồm cùng model/cấu hình ở hai nguồn, một cấu hình khác, ít nhất hai mốc giá, trường hợp thiếu giá/tồn kho và ngừng bán; kèm khóa nguồn, ID chuẩn hóa và timestamp. Dùng mẫu đó để chốt mapping, kiểm tra cập nhật lặp không tạo trùng và quan sát cũ không ghi đè mới, rồi mới thay seed bằng adapter thật.

[V1](../src/main/resources/db/migration/V1__init_schema.sql) đã tạo 15 bảng; [V2](../src/main/resources/db/dev/V2__sample_catalog.sql) là seed dev/test; V3 trong db/dev cập nhật tên Thuận Computer, không đổi ID nvt. Không sửa migration đã áp dụng; migration chung mới dùng số chưa trùng, từ V4. Không đưa seed giả vào database production và không chuyển DB dev đã có V2 thành production.

Thiết kế web hiện hành: [schema](diagrams/schema-decimal.drawio), [database](database.md), [API](api-contracts.md), [tracking](tracking-events.md). Tài liệu này không thay thế hoặc sửa bản vẽ/Word Gold của phía DE.
