# Hợp đồng dữ liệu cần chốt với Gold

Đối chiếu backend, SQL và trao đổi đã cung cấp ngày **05/11/2026**. Đây là yêu cầu tích hợp của web để thống nhất với phía DE/AI, **chưa phải hợp đồng Gold đã được hai bên xác nhận**. Web hiện chạy PostgreSQL với seed dev/test; chưa có adapter/job nhận Gold, worker gửi DE hoặc kết nối AI thật.

## 1. Ranh giới và nguồn dữ liệu

Thiết kế đích: pipeline chuẩn hóa Gold rồi upsert vào schema `serving`; web chỉ đọc catalog. Schema `app` chứa tài khoản, giỏ, sự kiện, yêu cầu/kết quả đề xuất và hội thoại do web sinh ra. Events dự kiến được gửi sang DE sau khi chốt giao thức. Hiện repo dùng PostgreSQL qua JDBC; Supabase chỉ là lựa chọn triển khai sau này, chưa có cấu hình hay kết nối Supabase từ xa.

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

## 3b. Giả định web đang dùng với dữ liệu Supabase (14/11/2026, cần xác nhận)

Web đọc trực tiếp các bảng `public` của pipeline. Các quy đổi dưới đây nằm ở một chỗ (`CatalogRepository.PRICE`/`AVAILABILITY`, `ProductContent`) để sửa nhanh khi nhóm dữ liệu trả lời:

1. **Tình trạng hàng.** `stock_status` chỉ có `REPORTED`/`UNKNOWN`. Web coi `REPORTED` + `stock_quantity > 0` là còn hàng, `= 0` là hết hàng, còn lại là chưa rõ. Phong Vũ báo số lượng 0 cho khoảng 9.500 listing: cần xác nhận 0 nghĩa là hết hàng hay "không công bố số lượng".
2. **Giá 0.** `price = 0` hoặc `price_status = ZERO` (khoảng 4.400 listing) được coi là chưa có giá. `product_catalog_current.min_price` hiện tính cả giá 0, nên web tự tổng hợp giá từ bảng gốc.
3. **Danh mục.** Khoảng 84% sản phẩm chưa có `category_key`; web gom vào mục "Chưa phân loại". Tên danh mục tiếng Việt và icon lấy theo `category_code` (`common/CatalogLabels`).
4. **Thông số.** Hầu hết dòng `product_specifications` là trường kỹ thuật của trang gốc (`url_path`, `small_image`, `meta_title`...). Web chỉ hiện dòng có `attribute_key` và dòng thô có tên đọc được, bỏ giá trị là URL/JSON.
5. **Ghép sản phẩm giữa nhà bán.** `product_groups.identity_status` đều `provisional`; khoảng 99% sản phẩm chỉ có một nhà bán nên bảng so sánh giá hiện chỉ có ý nghĩa với vài trăm sản phẩm.
6. **Tìm kiếm.** Web tìm không dấu trên chỉ mục trong bộ nhớ. Nếu muốn chuyển việc này vào database, cần extension `unaccent`/`pg_trgm` (Supabase có sẵn nhưng chưa bật) và cột/index tìm kiếm trên bảng của pipeline.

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
