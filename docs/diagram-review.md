# Rà soát use case, ERD Chen và schema

Đối chiếu trạng thái triển khai ngày **05/11/2026**. Các mục ký pháp/quy tắc bên dưới mô tả thiết kế; mức triển khai của từng chức năng nằm trong [bảng 25 use case](diagram-data-mapping.md).

ERD Chen và schema được vẽ lại **04/11/2026**, đối chiếu với use case đã chốt ngày **03/11/2026** và rule: dữ liệu sản phẩm/giá lấy từ website nhà bán qua crawler và pipeline; nhà bán không tự điều chỉnh giá trên Smart Store. Rule này thay thế phương án tài khoản nhà bán và Admin duyệt đề nghị trước đây.

Phạm vi bản vẽ là **hệ thống hoàn thiện của đồ án**, không phải khẳng định mọi chức năng đã chạy trong demo. **SQL/API và backend mẫu đã triển khai; Gold/AI, cá nhân hóa và gửi sự kiện sang DE còn chờ.**

Bộ hiện hành gồm `erd-chen-final.drawio`, `schema-decimal.drawio`, `use-case-final.drawio` trong `docs/diagrams/`. Mỗi loại chỉ giữ một file hiện hành. ERD/schema là tài liệu mới với ID sheet/đối tượng mới; toàn bộ cột và thuộc tính nghiệp vụ đã được đối chiếu với use case. Sheet 1 luôn là tổng quan đầy đủ, các sheet sau là chi tiết.

## 1. Ba bản vẽ hiện hành

| File | Sheet 1: tổng quan đầy đủ | Các sheet chi tiết |
| --- | --- | --- |
| [Use case](diagrams/use-case-final.drawio) | 25 use case, 5 actor; 40 association trực tiếp, 4 extend | 02 Khám phá và chức năng dùng chung; 03 Tài khoản và chức năng cá nhân; 04 Quản trị; 05 Tích hợp AI và DE |
| [ERD Chen](diagrams/erd-chen-final.drawio) | 12 thực thể, 16 quan hệ, thuộc tính nghiệp vụ | 02 Catalog và giá; 03 Tài khoản, giỏ và hành vi; 04 Đề xuất và cá nhân hóa; 05 Hội thoại và thẻ |
| [Schema quan hệ](diagrams/schema-decimal.drawio) | 15 bảng, toàn bộ cột/khóa, 19 quan hệ FK | 02 Catalog và giá; 03 Tài khoản, giỏ và hành vi; 04 Yêu cầu và kết quả đề xuất; 05 Hội thoại và thẻ; 06 Khóa, ràng buộc và phạm vi |

Cả ba file bắt đầu bằng **sheet 01 tổng quan**, có toàn bộ mô hình và đường liên kết. Phóng to để đọc tổng quan; dùng các tab sau để xem từng nhóm. Trên tổng quan, mỗi bảng/thực thể chỉ xuất hiện một lần. Các đối tượng ghi “tham chiếu” ở trang chi tiết là cùng đối tượng, không phải bảng mới.

Ảnh xem trước: [Use case](diagrams/previews/use-case-final.png) · [ERD Chen](diagrams/previews/erd-chen-final.png) · [Schema](diagrams/previews/schema-decimal.png).

Bảng [đối chiếu đầy đủ 25 use case với dữ liệu](diagram-data-mapping.md) giải thích từng chức năng được hỗ trợ ở đâu. Lần vẽ lại bổ sung `needs_text`, `preferences` và `personalized` trong yêu cầu đề xuất để lưu đầu vào và trạng thái cá nhân hóa; các cột này đã có trong SQL V1.

### Chốt góp ý về schema

- Tất cả 5 cột tiền/ngân sách dùng `NUMERIC(19,2)` (VND), ánh xạ Java `BigDecimal`: `offers.price`, `offers.original_price`, `price_history.price`, `recommendation_results.price_snapshot`, `recommendation_requests.max_budget`.
- `categories.icon` đổi thành `icon_url TEXT NULL` để lưu URL ảnh. Giữ `sort_order` và ID chuỗi ổn định từ Gold.
- `updated_at` giữ `TIMESTAMPTZ`; `MM-DD-YYYY` là định dạng hiển thị. Ví dụ dữ liệu danh mục có đủ 7 giá trị trong [database.md](database.md).
- Đã sửa sheet tổng quan và các sheet chi tiết; đây là thiết kế đã chốt, SQL/API/backend mẫu đã đồng bộ.

## 2. Phạm vi và quyền

- Website tìm kiếm, so sánh, đề xuất và chuyển sang trang nhà bán để mua; không xử lý đơn hàng, thanh toán, vận chuyển.
- Theo thiết kế đích, catalog/giá/tình trạng còn hàng được pipeline thu thập, chuẩn hóa và đồng bộ tự động. Hiện web chỉ nạp seed dev/test, chưa có pipeline này. Giá mới xuất hiện sau lần crawl và đồng bộ tiếp theo; chưa chốt tần suất nên không gọi là realtime.
- Không có tài khoản nhà bán, màn hình sửa giá, đề nghị hồ sơ/chào bán hoặc bước Admin duyệt giá. Nhà bán vẫn là thực thể dữ liệu để xác định nguồn giá và link mua.
- Một mẫu sản phẩm có nhiều biến thể; chỉ xét hàng mới. So sánh các chào bán của cùng biến thể.
- Giỏ, sự kiện, lịch sử đề xuất, lịch sử giá và hội thoại lưu database. Dữ liệu cá nhân khôi phục theo tài khoản đăng nhập.

| Vai trò trong use case | Phạm vi thiết kế |
| --- | --- |
| Khách chưa đăng ký | Xem danh sách, tìm kiếm, lọc, sắp xếp, xem chi tiết/nhà cung cấp/lịch sử giá, so sánh, nhận đề xuất, mở link mua và đăng ký |
| Người dùng đã đăng ký | Dùng cùng các use case công khai; đăng nhập/đăng xuất; giỏ, chat/thẻ sản phẩm, lịch sử, hồ sơ và cá nhân hóa sau khi đăng nhập |
| Quản trị viên | Association trực tiếp tới đăng nhập, đăng xuất, thống kê, quản lý tài khoản/phân quyền, kiểm tra catalog và độ mới của giá |
| Dịch vụ AI / Đề xuất | Tạo đề xuất theo nhu cầu, cá nhân hóa và trả lời chat |
| Hệ thống DE / Pipeline Gold | Đồng bộ catalog/giá từ Gold vào serving và nhận sự kiện hành vi |

Nhà cung cấp **không phải actor** của Smart Store. Sáu nguồn trong bộ mẫu: **FPT Shop, CellphoneS, PhongVũ, Thuận Computer, Hoàng Hà Mobile, Phúc Anh**; đã xác nhận NVT là Thuận Computer, giữ mã nguồn `nvt`. Dữ liệu thật sẽ do DE crawl; người dùng được chuyển tới link sản phẩm của nguồn tương ứng. Không có vai trò, tài khoản hay association nhà cung cấp trong use case.

Hai actor khách hàng phân biệt việc **đã có tài khoản**. Người dùng đã đăng ký nhưng chưa đăng nhập vẫn có quyền công khai; dữ liệu cá nhân chỉ truy cập khi có phiên hợp lệ. Một người có thể đóng nhiều vai trò: Admin sử dụng chức năng khách hàng dưới actor Người dùng đã đăng ký. Không dùng đường kế thừa actor để thay thế association trong use case hiện hành.

Bỏ tài khoản nhà bán là cách áp dụng phạm vi mới vào cả ba mô hình. Quyền Admin **giám sát dữ liệu đã đồng bộ** là lựa chọn thiết kế để giữ ranh giới pipeline ghi/web đọc; không suy ra từ ảnh rằng Admin được sửa trực tiếp Gold. Dữ liệu nguồn sai hoặc ghép biến thể sai được nhóm DE xử lý.

Tài khoản chỉ có CUSTOMER/ADMIN; tự đăng ký là CUSTOMER. Chưa thiết kế giỏ ẩn danh. Session khách không bảo đảm khôi phục lịch sử khi đổi thiết bị/xóa cookie. Giữ lựa chọn tối đa một offer hiện hành cho mỗi cặp nhà bán–biến thể, chưa xét chi nhánh/combo/giá thành viên. Rating chưa có nguồn thống nhất nên chưa đưa vào mô hình chuẩn.

## 3. Quyền ghi và cập nhật giá

Đây là luồng tích hợp đích, chưa chạy trong backend mẫu. Hiện Flyway V2 nạp serving ở dev/test; web đọc serving và ghi app. Job Gold, xử lý quan sát đến muộn và worker gửi events chưa được triển khai.

```text
Website nhà bán → Crawler → Lakehouse / Gold → Pipeline upsert → serving.*
                                                                     ↓ đọc
                                                             Smart Store Web
                                                                     ↓ ghi
                                                                   app.*

Smart Store Web → mở source_url → Website nhà bán để mua
app.events → đồng bộ có chống trùng → hệ thống DE
```

- Khi tích hợp thật, pipeline là bên ghi dữ liệu nghiệp vụ `serving`: categories, products, product_variants, suppliers, offers, price_history. Web chỉ đọc nhóm này.
- Web ghi `app`: tài khoản, giỏ, sự kiện, yêu cầu/kết quả gợi ý, hội thoại. Không có bảng đề nghị chờ duyệt.
- `crawled_at` là lúc quan sát nguồn; `updated_at` là lúc đồng bộ bản hiện hành vào serving. Chỉ áp dụng quan sát mới hơn để dữ liệu đến muộn không ghi đè giá mới.
- Cập nhật offer và thêm mốc lịch sử khi giá/tình trạng thay đổi trong cùng transaction. `price_history.recorded_at` lấy thời điểm quan sát nguồn; PK `(offer_id, recorded_at)` chống trùng khi retry cùng mốc.
- Thời điểm crawl không khẳng định lúc nhà bán thực sự đổi giá. Độ phân giải timestamp và xử lý quan sát trùng mốc cần chốt với DE.
- Pipeline giữ ID ổn định, upsert theo khóa; không xóa rồi nạp lại. Ngừng bán dùng `active = false`, giữ giỏ/lịch sử tham chiếu.

Ví dụ: giá cũ là 20 triệu, website nhà bán đổi thành 19 triệu. Sau khi crawler đọc được giá mới và pipeline đồng bộ thành công, Smart Store hiển thị 19 triệu và ghi mốc thay đổi. Không có bước gửi đề nghị hay Admin chấp thuận.

## 4. Các phần đã thay thế

| Thiết kế trước | Thiết kế hiện hành |
| --- | --- |
| Role SUPPLIER và users.supplier_id | Chỉ CUSTOMER/ADMIN; bỏ quan hệ tài khoản–nhà bán |
| offer_change_requests, supplier_profile_requests | Bỏ hai bảng, hai thực thể và các quan hệ gửi/duyệt/mục tiêu |
| PENDING/APPROVED/...; submitted_by/reviewed_by | Bỏ toàn bộ quy trình kiểm duyệt |
| managed_by, version, base_version của cơ chế đa bên ghi | Bỏ; catalog chỉ do pipeline ghi |
| Nguồn lịch sử PIPELINE/SELLER/ADMIN | Bỏ phân loại này; lịch sử từ quan sát nguồn qua pipeline |
| Actor Nhà bán/Website nhà bán | Bỏ cả hai khỏi use case; giữ nhà cung cấp như dữ liệu nguồn và đích URL |
| Gửi/hủy/duyệt/từ chối/công bố đề nghị | Bỏ các use case này và include chấp thuận → công bố |
| Admin sửa catalog/giá | Admin giám sát; DE xử lý nguồn/quy trình chuẩn hóa |
| Pipeline chỉ sửa dòng thuộc PIPELINE | Pipeline cập nhật toàn bộ catalog/giá từ Gold |

## 5. Đối chiếu ba mô hình

| Chức năng | Thực thể/quan hệ Chen | Bảng |
| --- | --- | --- |
| Tìm kiếm, chọn cấu hình | DANH MỤC, SẢN PHẨM, BIẾN THỂ | categories, products, product_variants |
| So sánh, mở trang mua | NHÀ CUNG CẤP, CHÀO BÁN | suppliers, offers |
| Lịch sử giá | LỊCH SỬ GIÁ, CÓ LỊCH SỬ | price_history |
| Đăng nhập/quản lý tài khoản | NGƯỜI DÙNG | users |
| Giỏ nhu cầu | GIỎ NHU CẦU, CHỨA | carts, cart_items |
| Lịch sử xem/click, đồng bộ DE | SỰ KIỆN | events |
| Gợi ý chung/cá nhân, xem lại | YÊU CẦU ĐỀ XUẤT, ĐỀ XUẤT | recommendation_requests, recommendation_results |
| Chat và thẻ sản phẩm | HỘI THOẠI, TIN NHẮN, NHẮC ĐẾN | chat_conversations, chat_messages, chat_message_products |
| Dashboard/giám sát | Truy vấn dữ liệu đã có | Không cần thêm bảng dashboard |

Chen có 12 thực thể, schema có 15 bảng vì ba quan hệ N–N có thuộc tính được ánh xạ thành bảng liên kết:

- CHỨA → `cart_items`, PK `(cart_id, offer_id)`.
- ĐỀ XUẤT → `recommendation_results`, PK `(request_id, offer_id)`, UQ `(request_id, position)`.
- NHẮC ĐẾN → `chat_message_products`, PK `(message_id, product_id)`, UQ `(message_id, position)`.

## 6. Ký pháp và ràng buộc cần giữ

Use case mô tả mục tiêu của actor, không phải sơ đồ thứ tự màn hình. Ảnh người dùng cung cấp chỉ là tham khảo cách trình bày; không sao chép quan hệ chưa đúng logic.

Bố cục hiện hành đặt chức năng công khai giữa hai actor khách hàng; chức năng cá nhân, quản trị và tích hợp thành các vùng riêng. Các association của hai nhóm khách hàng tiếp cận chức năng dùng chung từ hai phía để giảm giao cắt. Giữ 25 use case và 5 actor duy nhất trên sheet tổng quan; không nhân đôi đối tượng để làm sơ đồ có vẻ đơn giản hơn.

Khung chữ nhật ranh giới hệ thống là trợ giúp trực quan tùy chọn, nên bản này dùng tiêu đề **Smart Store Web** để xác định subject, không vẽ một khung bao lấy cả actor. Mọi use case là chức năng của Smart Store Web; actor AI và DE là bên ngoài. Xem [IBM — System boundary](https://www.ibm.com/docs/en/dma?topic=diagrams-defining-boundaries-system).

Association là đường liền không mũi tên, nối trực tiếp actor–use case. **Không có extend/include giữa actor và use case, cũng không có đường actor–actor trong bản hiện hành.** Trên tổng quan, mỗi chức năng dùng chung là một ellipse duy nhất. Các sheet chi tiết biểu diễn cùng chức năng, không tạo chức năng mới.

Tách tên cũ “Tìm kiếm, lọc và sắp xếp” thành `Tìm kiếm sản phẩm`, `Lọc sản phẩm`, `Sắp xếp sản phẩm`, bổ sung use case cơ sở `Xem danh sách sản phẩm`. Đổi các tên mơ hồ thành mục tiêu cụ thể: `Xem chi tiết sản phẩm`, `Nhận đề xuất sản phẩm và nhà cung cấp`, `So sánh giá cùng biến thể giữa các nhà cung cấp`, `Mở trang sản phẩm tại nhà cung cấp`.

**Không nối Đăng ký → Đăng nhập hoặc Đăng xuất bằng extend.** Trong luồng đang chọn, đăng ký hoàn thành khi tạo tài khoản; sau đó người dùng có thể đăng nhập. Thứ tự sử dụng không tự tạo quan hệ extend. Đăng nhập cũng dùng được ở các lần quay lại mà không cần đăng ký lần nữa; đăng xuất cần có phiên trước đó. Không bắt buộc mọi sơ đồ phải có include.

| Use case | Actor trực tiếp | Tiền điều kiện |
| --- | --- | --- |
| Đăng ký tài khoản | Khách chưa đăng ký | Chưa có tài khoản cho email đó; không cho tự chọn ADMIN |
| Đăng nhập | Người dùng đã đăng ký, Quản trị viên | Tài khoản tồn tại và ACTIVE; chưa có phiên hợp lệ |
| Đăng xuất | Người dùng đã đăng ký, Quản trị viên | Có phiên đăng nhập |
| Giỏ, lịch sử, hồ sơ, chat/thẻ sản phẩm | Người dùng đã đăng ký | Có phiên; chỉ truy cập dữ liệu của chính tài khoản |
| Cá nhân hóa đề xuất | Người dùng đã đăng ký, AI | Có phiên, cho phép cá nhân hóa và đủ dữ liệu phù hợp; hiện chưa triển khai |
| Thống kê, quản lý tài khoản, kiểm tra dữ liệu | Quản trị viên | Có phiên, ACTIVE, role ADMIN |

`extend` đi **từ use case bổ sung về use case cơ sở**, dùng đường nét đứt và đầu mũi tên mở. Use case cơ sở vẫn có ý nghĩa và hoàn thành được khi phần bổ sung không chạy. Quy tắc này được đối chiếu với [IBM — Extend relationships](https://www.ibm.com/docs/en/dma?topic=diagrams-extend-relationships) và [IBM — Extension points](https://www.ibm.com/docs/en/dma?topic=diagrams-extension-points).

| Use case mở rộng → cơ sở | Điểm mở rộng trong cơ sở | Điều kiện |
| --- | --- | --- |
| Lọc sản phẩm → Xem danh sách sản phẩm | Điều chỉnh kết quả | Người dùng chọn bộ lọc |
| Sắp xếp sản phẩm → Xem danh sách sản phẩm | Điều chỉnh kết quả | Người dùng chọn cách sắp xếp |
| Cá nhân hóa đề xuất → Nhận đề xuất sản phẩm và nhà cung cấp | Xếp hạng kết quả | Có phiên, cho phép cá nhân hóa và đủ dữ liệu; nếu không vẫn có đề xuất theo nhu cầu/ngân sách |
| Xem thẻ sản phẩm trong câu trả lời → Chat tư vấn sản phẩm | Hiển thị câu trả lời | AI trả ID sản phẩm hợp lệ; không có thẻ thì chat vẫn hoàn thành |

Actor vẫn có association trực tiếp tới các chức năng mở rộng họ sử dụng. Tracking là xử lý có điều kiện, không include bắt buộc từ mọi thao tác. Không thêm chức năng đặt hàng, thanh toán hoặc quản trị của nhà cung cấp.
Phạm vi Smart Store Web gồm Serving DB; DE/Pipeline là actor bên ngoài ghi dữ liệu vào đó. Use case đồng bộ không khẳng định phải có HTTP endpoint ingest. DB không phải actor; crawler/Gold thuộc DE, không phải thao tác trực tiếp của khách.

Chen dùng min–max: `(0,N)` cạnh thực thể là số lần mỗi bản thể tham gia quan hệ; không đọc đảo đầu như chân quạ. Không lặp FK dưới dạng thuộc tính khi quan hệ đã thể hiện thông tin. LỊCH SỬ GIÁ là thực thể yếu, CÓ LỊCH SỬ là quan hệ định danh; `recorded_at` là khóa bộ phận, khóa đầy đủ `(offer_id, recorded_at)`.

Schema: PK = khóa chính, FK = khóa ngoại, UQ = duy nhất, NN = không được NULL, NULL = cho phép chưa có giá trị. Ký hiệu `?` trước đây đã được đổi thành `NULL` trên tất cả sheet để tránh hiểu là chưa xác định. NULL khác chuỗi rỗng và khác số 0; ví dụ `price` NULL nghĩa là chưa biết giá, `brand` NULL nghĩa là chưa có thông tin hãng. Các ràng buộc chính:

- UQ `(product_id, variant_key)`, `(variant_id, supplier_id)`; variant_key chuẩn hóa RAM/dung lượng/màu. `specs` JSONB cần thống nhất tên/đơn vị, không tự động bảo đảm chuẩn hóa nội dung.
- Giá có giá trị phải > 0; thiếu giá dùng NULL. Giá gốc NULL hoặc ≥ giá bán khi giá bán đã biết. Chỉ gợi ý mua với giá/tồn kho và chuỗi category/product/variant/supplier/offer hợp lệ.
- availability: IN_STOCK / LOW_STOCK / OUT_OF_STOCK / UNKNOWN. Quantity giỏ là nhu cầu 1–99, không giữ tồn kho.
- Một người có 0..1 giỏ; giỏ thuộc đúng một người: `carts.user_id` là FK NN UQ.
- Events có thể thiếu user. Nếu cùng có product_id và offer_id thì service kiểm tra chúng khớp qua variant. Retry giữ UUID; synced_at không đồng nghĩa được xóa lịch sử. Click không chứng minh đã mua hàng.
- Tracking opt-out dừng sự kiện tùy chọn và việc dùng chúng để cá nhân hóa; giỏ/chat chủ động lưu vẫn là dữ liệu chức năng. Chính sách lưu/xóa cần chốt riêng.
- Yêu cầu đề xuất lưu nhu cầu `needs_text`, bộ lọc `preferences` (JSON object) và cờ `personalized` tại thời điểm yêu cầu. Khách có user_id NULL; cá nhân hóa cần tài khoản xác thực, sự cho phép và đủ dữ liệu. Có thể có 0 kết quả; score NULL khi fallback; price_snapshot giữ giá lúc gợi ý. SQL hiện có CHECK score 0–100; provider mẫu trả NULL. Phía AI chưa xác nhận thang điểm nên phải chốt ánh xạ trước tích hợp.
- Thứ tự tin nhắn duy nhất trong hội thoại. Chỉ tin ASSISTANT có thẻ; kiểm tra ID AI trả, không tạo catalog từ câu trả lời AI.
- Không cascade xóa catalog vào giỏ/lịch sử. FK cùng kiểu PK, thêm index theo truy vấn. Quy tắc liên bảng/thứ tự đồng bộ cần service/transaction/trigger, không giả định CHECK đọc bảng khác.

Căn cứ ký pháp đã dùng: [OMG UML 2.5.1, chương 18](https://www.omg.org/spec/UML/2.5.1/PDF), [bài giảng ER của CMU](https://www.cs.cmu.edu/~christos/courses/dbms.S13/slides/02ERdiagrams.pdf), [PostgreSQL — Constraints](https://www.postgresql.org/docs/current/ddl-constraints.html).

## 7. Cần chốt khi nối Gold và AI

1. Gold tách model/biến thể chưa, khóa ghép cấu hình giữa các nhà bán và bên cấp/duy trì ID ổn định.
2. Lịch crawl/đồng bộ, timestamp, xử lý dữ liệu cũ/lỗi/thiếu giá và ngừng bán.
3. AI trả offer_id hay product_id/variant_id; bản vẽ đề xuất offer_id cho xếp hạng mua và product_id cho thẻ chat.
4. Thang điểm, model_version, timeout, fallback và lọc offer hợp lệ.
5. Thời hạn lưu events/chat/gợi ý; giao thức gửi DE, chống trùng và xác nhận tiếp nhận.

Các tài liệu database/API/tracking đã cập nhật theo backend chạy dữ liệu mẫu. Bản vẽ thể hiện phạm vi hoàn thiện; gợi ý hiện là FALLBACK và chat là kịch bản, chưa coi là đã tích hợp AI/Gold.

## 8. Kiểm tra

Kiểm tra XML, ID duy nhất, mọi đầu nối/cha tồn tại; đối chiếu tổng quan với chi tiết về bảng/cột/FK, thực thể/quan hệ/thuộc tính, use case/actor/association. Kiểm tra loại bỏ toàn bộ cấu trúc nhà bán đăng nhập/kiểm duyệt, giữ suppliers–offers ở dữ liệu, bỏ cả actor Website nhà bán ở use case. Kiểm tra đúng hai nhóm khách hàng, association trực tiếp, use case dùng chung không trùng và chiều/điều kiện của 4 extend; xuất draw.io để kiểm tra trực quan. Dùng scripts/check-schema.py đối chiếu SQL với schema.

BackendIntegrationTest và StorefrontTest kiểm thử migration/dữ liệu mẫu trên PostgreSQL, đăng nhập/CSRF, quyền sở hữu, giỏ, tracking, đề xuất, chat và Admin.

Lượt backend 04/11 giữ nguyên mô hình/use case, đồng bộ V1 và thay DemoCatalog bằng dữ liệu PostgreSQL. Đã bỏ endpoint nhà bán gửi offers, giỏ ẩn danh, điểm AI/rating giả và test giỏ localStorage. Không chỉnh file Gold của phía DE; các điểm chưa thống nhất vẫn nằm trong gold-data-requirements.md.

Lượt kiểm thử backend ngày 05/11 (trước lượt rà tài liệu này): build thành công, 24 kiểm thử Java và 2 kiểm thử JavaScript đạt; SQL khớp 15 bảng/19 FK trên toàn bộ sheet schema. Kiểm tra trình duyệt đạt đăng ký/đăng nhập, giỏ lưu sau đăng nhập lại, đề xuất, mở lại hội thoại/lịch sử và dashboard Admin. Sửa thao tác thêm vào giỏ trong lúc dữ liệu giỏ đang tải.

Lượt rà tài liệu 05/11: đối chiếu controller/service, JavaScript, SQL và cấu hình; bổ sung trạng thái từng use case, giới hạn API/UI và các điểm Gold chưa xác nhận. Chỉ sửa README và Markdown trong docs; không đổi logic backend, migration hoặc bản vẽ. Kiểm tra lại liên kết nội bộ, XML sơ đồ và đối chiếu SQL/schema; không chạy lại bộ kiểm thử runtime cho lượt chỉ sửa tài liệu này.
