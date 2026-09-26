# Smart Store Web

Smart Store Web là dự án website hỗ trợ khách hàng tìm kiếm sản phẩm, so sánh nhà cung cấp, lưu nhu cầu mua sắm vào giỏ hàng và nhận đề xuất từ AI. Website dự kiến ghi nhận hành vi người dùng, tiếp nhận thông tin giao dịch từ nhà cung cấp và đồng bộ dữ liệu với hệ thống Data Engineering (DE).

README này mô tả trách nhiệm dự kiến của toàn bộ thư mục và các tệp chính để các thành viên thống nhất nơi đặt mã nguồn, giao diện, cấu hình và tài liệu.

**Trạng thái hiện tại:** đã có bản frontend chạy bằng **Spring Boot 3.5.16 + Thymeleaf, Java 21**, CSS và JavaScript thuần. Giao diện bám theo bản phác thảo Lovable: nền xanh nhạt, màu navy, các thẻ danh mục/sản phẩm và khung so sánh nhà cung cấp. Trợ lý minh họa, ghi nhận hành vi phía trình duyệt và bảng so sánh nhà cung cấp đã có trong bản này. Các mô-đun backend bên dưới vẫn là kiến trúc dự kiến; thiết kế nằm trong `docs/`.

## Chạy bản frontend

Cần JDK 21; Maven Wrapper tự tải Maven 3.9.11 trong lần chạy đầu (cần Internet).

```bash
./mvnw spring-boot:run
```

Windows: `mvnw.cmd spring-boot:run`. Nếu đã cài Maven, dùng `mvn spring-boot:run`.
Mở **http://localhost:8080**. Đổi cổng bằng `PORT=8081 ./mvnw spring-boot:run`.
Không cần database, Node.js hay khóa API.

```bash
./mvnw verify
java -jar target/smart-store-web-0.0.1-SNAPSHOT.jar
```

Nếu muốn dùng lại cache riêng của workspace khi đã có `.local-m2/`, thêm `-Dmaven.repo.local=.local-m2` vào lệnh Maven.

| Trang | Đường dẫn | Chức năng hiện có |
| --- | --- | --- |
| Trang chủ | `/` | Tìm kiếm, 8 danh mục, 8 sản phẩm nổi bật, giới thiệu đề xuất |
| Sản phẩm | `/products` | Tìm theo từ khóa không dấu, lọc danh mục/tồn kho, sắp xếp giá/đánh giá, trạng thái không có kết quả |
| Chi tiết | `/products/dell-latitude-7420` | Thông số và so sánh 3 chào bán cho cùng sản phẩm |
| Danh mục | `/categories` | Chuyển đến sản phẩm theo từng danh mục |
| Nhà cung cấp | `/suppliers`, `/suppliers/tech` | Danh sách và chào bán riêng của từng nhà cung cấp |
| So sánh | `/suppliers/compare` | Bảng sản phẩm × nhà cung cấp, đánh dấu ô rẻ nhất còn hàng, lọc theo danh mục |
| Giỏ nhu cầu | `/cart` | Lưu bằng localStorage, tăng/giảm/xóa, tổng giá, đồng bộ giữa tab |
| Đề xuất | `/recommendations` | Lọc theo ngân sách và danh mục, sắp theo điểm minh họa |
| Kết quả đề xuất | `/recommendations/results` | Danh sách xếp hạng đầy đủ, thanh điểm, đổi thứ tự theo điểm/giá ngay trên trang |
| Đăng nhập | `/login` | Giao diện xem trước, trường nhập vô hiệu hóa khi chưa nối xác thực |
| Đăng ký | `/register` | Giao diện xem trước, không gửi dữ liệu đi |
| Trang cá nhân | `/profile` | Sản phẩm đã xem và số lượt hoạt động đọc từ trình duyệt, công tắc tạm dừng ghi nhận |
| Admin | `/admin` | Tổng quan dữ liệu mẫu, chỉ đọc, không quản lý dữ liệu thật |

**Phạm vi demo:** 14 sản phẩm, 3 nhà cung cấp, 42 chào bán. Giá, tồn kho, đánh giá và điểm AI đều là mẫu. Chưa kết nối AI/DE, database, xác thực hay thanh toán. Trợ lý trả lời theo kịch bản soạn sẵn; ghi nhận hành vi chỉ lưu trong `localStorage` và không gửi đi đâu. Trang Admin công khai chỉ chứa dữ liệu mẫu; phải bổ sung xác thực/phân quyền trước khi kết nối dữ liệu thật. Giỏ phân biệt từng chào bán; chào bán hết hàng không thể thêm vào giỏ.

### Nơi chỉnh giao diện và nối dữ liệu

- `templates/home/index.html`: trang chủ; `templates/fragments/`: header, footer, thẻ sản phẩm và hình danh mục dùng chung.
- `static/css/main.css`: màu sắc, bố cục, các breakpoint cho desktop/tablet/mobile.
- `static/js/main.js`: menu điện thoại, thông báo; `static/js/cart.js`: giỏ hàng trên trình duyệt.
- `static/js/tracking.js`: ghi nhận hành vi và dựng lại lịch sử cho `/profile`; `static/js/chatbot.js`: trợ lý theo kịch bản; `static/js/recommendation.js`: mức ngân sách gợi ý và đổi thứ tự kết quả.
- `templates/fragments/chatbot-widget.html`: widget trợ lý, nhúng sẵn trong `fragments/footer` nên có trên mọi trang dùng footer.
- `product/service/DemoCatalog.java`: nguồn dữ liệu mẫu duy nhất, tách sản phẩm và chào bán; thay bằng service/API khi backend sẵn sàng.
- `home/controller/StorefrontController.java`: route và dữ liệu cho các template.
- `src/test/java/vn/nhom05/smartstore/StorefrontTest.java`: kiểm tra render các trang, tìm kiếm, escape đầu vào, tồn kho, lỗi 404 và tài nguyên tĩnh (38 test).
- `src/test/js/cart.test.cjs`: kiểm tra giỏ hàng, chạy riêng bằng `node --test src/test/js/cart.test.cjs` (không nằm trong `mvnw verify`).
- `docs/`: kiến trúc, hợp đồng API, mô hình dữ liệu và danh sách sự kiện hành vi.

Java/Spring Boot tương thích theo [tài liệu Spring Boot 3.5](https://docs.spring.io/spring-boot/3.5/system-requirements.html). Phần mô tả cấu trúc bên dưới bao gồm cả các mô-đun dự kiến chưa triển khai.

## Cấu trúc thư mục

```text
smart-store-web/
│
├── pom.xml                              # Dependency và cấu hình Maven
├── mvnw                                 # Chạy Maven trên macOS/Linux
├── mvnw.cmd                             # Chạy Maven trên Windows
├── .mvn/
│   └── wrapper/                         # Cấu hình Maven Wrapper
│
├── .gitignore
├── .env.example                         # Mẫu biến môi trường, không chứa mật khẩu thật
├── README.md                            # Giới thiệu và hướng dẫn chạy
│
├── docs/
│   ├── architecture.md                  # Kiến trúc website
│   ├── database.md                      # Thiết kế cơ sở dữ liệu
│   ├── api-contracts.md                 # Quy ước API với AI và hệ thống DE
│   └── tracking-events.md               # Quy ước sự kiện xem, click, giỏ hàng
│
├── src/
│   ├── main/
│   │   ├── java/
│   │   │   └── vn/nhom05/smartstore/
│   │   │       │
│   │   │       ├── SmartStoreApplication.java
│   │   │       │
│   │   │       ├── config/               # Cấu hình chung
│   │   │       │   ├── WebConfig.java
│   │   │       │   └── SecurityConfig.java
│   │   │       │
│   │   │       ├── common/               # Thành phần dùng chung
│   │   │       │   ├── exception/        # Xử lý lỗi
│   │   │       │   ├── validation/       # Kiểm tra dữ liệu đầu vào
│   │   │       │   └── util/             # Hàm tiện ích
│   │   │       │
│   │   │       ├── home/
│   │   │       │   └── controller/       # Điều hướng trang chủ
│   │   │       │
│   │   │       ├── user/                 # Tài khoản khách hàng
│   │   │       │   ├── controller/
│   │   │       │   ├── service/
│   │   │       │   ├── repository/
│   │   │       │   ├── entity/
│   │   │       │   └── dto/
│   │   │       │
│   │   │       ├── supplier/             # Nhà cung cấp
│   │   │       │   ├── controller/
│   │   │       │   ├── service/
│   │   │       │   ├── repository/
│   │   │       │   ├── entity/
│   │   │       │   └── dto/
│   │   │       │
│   │   │       ├── product/              # Sản phẩm, tìm kiếm và lọc
│   │   │       │   ├── controller/
│   │   │       │   ├── service/
│   │   │       │   ├── repository/
│   │   │       │   ├── entity/
│   │   │       │   └── dto/
│   │   │       │
│   │   │       ├── cart/                 # Giỏ hàng lưu nhu cầu mua sắm
│   │   │       │   ├── controller/
│   │   │       │   ├── service/
│   │   │       │   ├── repository/
│   │   │       │   ├── entity/
│   │   │       │   └── dto/
│   │   │       │
│   │   │       ├── tracking/             # Ghi nhận hành vi khách hàng
│   │   │       │   ├── controller/       # Nhận sự kiện và chuyển hướng link mua
│   │   │       │   ├── service/
│   │   │       │   ├── repository/
│   │   │       │   ├── entity/
│   │   │       │   └── dto/
│   │   │       │
│   │   │       ├── conversion/           # Giao dịch phát sinh tại nhà cung cấp
│   │   │       │   ├── controller/       # Nhận thông báo xác nhận giao dịch
│   │   │       │   ├── service/
│   │   │       │   ├── repository/
│   │   │       │   ├── entity/
│   │   │       │   └── dto/
│   │   │       │
│   │   │       ├── recommendation/       # Hiển thị đề xuất nhà cung cấp
│   │   │       │   ├── controller/
│   │   │       │   ├── service/
│   │   │       │   └── dto/
│   │   │       │
│   │   │       ├── chatbot/              # Hội thoại với AI
│   │   │       │   ├── controller/
│   │   │       │   ├── service/
│   │   │       │   └── dto/
│   │   │       │
│   │   │       ├── integration/          # Kết nối các hệ thống bên ngoài
│   │   │       │   ├── ai/
│   │   │       │   │   ├── client/       # Gọi API AI của Minh Khôi
│   │   │       │   │   └── dto/          # Dữ liệu gửi/nhận từ AI
│   │   │       │   ├── lakehouse/
│   │   │       │   │   ├── client/       # Kết nối hệ thống DE của Nguyên
│   │   │       │   │   └── dto/
│   │   │       │   └── supplier/
│   │   │       │       ├── client/       # API nhà cung cấp nếu có
│   │   │       │       └── dto/
│   │   │       │
│   │   │       └── sync/                 # Đồng bộ dữ liệu website sang DE
│   │   │           ├── scheduler/        # Tác vụ chạy định kỳ
│   │   │           ├── service/          # Gửi dữ liệu, thử lại khi lỗi
│   │   │           ├── repository/
│   │   │           └── entity/           # Trạng thái và tiến độ đồng bộ
│   │   │
│   │   └── resources/
│   │       ├── application.yml          # Cấu hình chung
│   │       ├── application-dev.yml      # Cấu hình môi trường phát triển
│   │       ├── application-prod.yml     # Cấu hình môi trường triển khai
│   │       │
│   │       ├── templates/               # HTML có Thymeleaf
│   │       │   ├── fragments/           # Thành phần giao diện dùng lại
│   │       │   │   ├── head.html
│   │       │   │   ├── header.html
│   │       │   │   ├── footer.html
│   │       │   │   └── chatbot-widget.html
│   │       │   ├── home/
│   │       │   │   └── index.html
│   │       │   ├── auth/
│   │       │   │   ├── login.html
│   │       │   │   └── register.html
│   │       │   ├── user/
│   │       │   │   └── profile.html
│   │       │   ├── supplier/
│   │       │   │   ├── list.html
│   │       │   │   ├── detail.html
│   │       │   │   └── compare.html
│   │       │   ├── product/
│   │       │   │   ├── list.html
│   │       │   │   └── detail.html
│   │       │   ├── cart/
│   │       │   │   └── index.html
│   │       │   ├── recommendation/
│   │       │   │   ├── request.html
│   │       │   │   └── results.html
│   │       │   └── error/
│   │       │       ├── 404.html
│   │       │       └── 500.html
│   │       │
│   │       ├── static/                  # Tài nguyên trình duyệt tải trực tiếp
│   │       │   ├── css/
│   │       │   │   ├── main.css
│   │       │   │   ├── components/
│   │       │   │   └── pages/
│   │       │   ├── js/
│   │       │   │   ├── main.js
│   │       │   │   ├── cart.js
│   │       │   │   ├── tracking.js
│   │       │   │   ├── chatbot.js
│   │       │   │   └── recommendation.js
│   │       │   ├── images/
│   │       │   └── fonts/
│   │       │
│   │       └── db/
│   │           └── migration/           # SQL quản lý thay đổi schema bằng Flyway
│   │               └── V1__init_schema.sql
│   │
│   └── test/
│       ├── java/
│       │   └── vn/nhom05/smartstore/     # Test chia theo chức năng như mã nguồn
│       │       ├── cart/
│       │       ├── tracking/
│       │       ├── conversion/
│       │       └── sync/
│       └── resources/
│           └── application-test.yml
│
└── target/                              # Maven tự tạo, không đưa lên Git
```

## Thư mục gốc và cấu hình dự án

| Đường dẫn | Trách nhiệm |
| --- | --- |
| `smart-store-web/` | Thư mục gốc chứa toàn bộ mã nguồn, tài liệu và cấu hình website. |
| `.mvn/` | Chứa cấu hình Maven dành riêng cho dự án. |
| `.mvn/wrapper/` | Chứa cấu hình và các thành phần cần thiết của Maven Wrapper để thống nhất phiên bản Maven khi phát triển và build. Đã có cấu hình wrapper Maven 3.9.11. |
| `docs/` | Lưu tài liệu kỹ thuật và các thỏa thuận giữa nhóm website, AI và DE. |
| `src/` | Chứa mã nguồn ứng dụng, tài nguyên và mã kiểm thử. |
| `target/` | Chứa kết quả Maven sinh ra khi build, như mã đã biên dịch, tài nguyên đã xử lý, báo cáo kiểm thử và gói ứng dụng. Không sửa thủ công hoặc đưa lên Git. |

| Tệp | Mục đích dự kiến |
| --- | --- |
| `pom.xml` | Khai báo thông tin dự án, phiên bản Java, dependency và plugin build Maven. |
| `mvnw`, `mvnw.cmd` | Chạy Maven Wrapper trên macOS/Linux và Windows. Đã có wrapper để sử dụng trực tiếp. |
| `.gitignore` | Loại trừ các tệp sinh tự động, cấu hình cá nhân và bí mật khỏi Git; đã loại trừ `target/`, cache Maven cục bộ và tệp môi trường thực tế. |
| `.env.example` | Liệt kê tên biến môi trường và giá trị mẫu để người phát triển tạo cấu hình riêng; không chứa mật khẩu hay khóa thật. Việc nạp biến môi trường cần được cấu hình khi triển khai ứng dụng. |
| `README.md` | Giới thiệu dự án, giải thích cấu trúc và là nơi bổ sung hướng dẫn cài đặt, chạy ứng dụng khi có triển khai. |

## Tài liệu kỹ thuật trong docs

| Tệp | Nội dung cần quản lý |
| --- | --- |
| `architecture.md` | Kiến trúc tổng thể, trách nhiệm các mô-đun, luồng xử lý và quan hệ giữa website, AI, DE, nhà cung cấp. |
| `database.md` | Bảng dữ liệu, trường, khóa, quan hệ, ràng buộc và quy ước lưu trữ. |
| `api-contracts.md` | Hợp đồng API với AI và DE, cùng nhà cung cấp nếu có: endpoint, xác thực, request/response, mã lỗi, timeout và chính sách thử lại. |
| `tracking-events.md` | Danh sách và cấu trúc sự kiện như xem sản phẩm, click liên kết, thao tác giỏ hàng; quy ước thời gian, định danh và chống ghi nhận trùng. |

## Mã nguồn ứng dụng

### Các thư mục nền tảng

| Đường dẫn | Trách nhiệm |
| --- | --- |
| `src/main/` | Chứa mã nguồn và tài nguyên phục vụ ứng dụng khi chạy. |
| `src/main/java/` | Chứa mã nguồn Java. |
| `src/main/java/vn/nhom05/smartstore/` | Package gốc `vn.nhom05.smartstore`. Các cấp `vn/` và `nhom05/` tạo không gian tên; các mô-đun nghiệp vụ nằm bên dưới `smartstore/`. |

Các đường dẫn trong phần mô-đun bên dưới được tính từ `src/main/java/vn/nhom05/smartstore/`.

`SmartStoreApplication.java` là điểm khởi động ứng dụng Spring Boot.

### Cấu hình và thành phần dùng chung

| Thư mục | Trách nhiệm |
| --- | --- |
| `config/` | Tập trung cấu hình dùng trên toàn ứng dụng. `WebConfig.java` dành cho cấu hình web/MVC; `SecurityConfig.java` dành cho xác thực, phân quyền và các quy tắc bảo vệ truy cập. |
| `common/` | Chứa thành phần tái sử dụng giữa nhiều mô-đun, không thuộc riêng một nghiệp vụ. |
| `common/exception/` | Định nghĩa ngoại lệ và xử lý lỗi tập trung để trả trang lỗi hoặc phản hồi API nhất quán. |
| `common/validation/` | Chứa quy tắc, annotation và bộ kiểm tra dữ liệu đầu vào dùng chung. |
| `common/util/` | Chứa hàm tiện ích nhỏ, chẳng hạn xử lý chuỗi, thời gian hoặc định dạng; tránh đưa nghiệp vụ của từng mô-đun vào đây. |

### Quy ước các tầng trong mô-đun

| Thư mục con | Trách nhiệm |
| --- | --- |
| `controller/` | Nhận HTTP request, tiếp nhận và kiểm tra đầu vào, gọi service, trả dữ liệu hoặc chọn trang giao diện. |
| `service/` | Xử lý nghiệp vụ và điều phối các thao tác, giao dịch dữ liệu, repository hoặc tích hợp liên quan. |
| `repository/` | Đọc và ghi dữ liệu trong cơ sở dữ liệu của website. |
| `entity/` | Định nghĩa đối tượng ánh xạ dữ liệu lưu trữ và các quan hệ giữa chúng. |
| `dto/` | Định nghĩa dữ liệu trao đổi giữa các tầng hoặc qua API; tách dữ liệu đầu vào/đầu ra khỏi entity lưu trữ. |

### Các mô-đun nghiệp vụ

| Thư mục | Chức năng và trách nhiệm các thư mục con |
| --- | --- |
| `home/` | Phục vụ trang chủ. `home/controller/` điều hướng yêu cầu trang chủ và chuẩn bị dữ liệu hiển thị. |
| `user/` | Quản lý tài khoản khách hàng. `controller/` nhận yêu cầu đăng ký, đăng nhập, hồ sơ; `service/` xử lý nghiệp vụ tài khoản; `repository/` truy cập dữ liệu người dùng; `entity/` mô tả dữ liệu tài khoản; `dto/` chứa dữ liệu biểu mẫu và phản hồi. |
| `supplier/` | Quản lý thông tin nhà cung cấp. `controller/` phục vụ danh sách, chi tiết và so sánh; `service/` xử lý nghiệp vụ nhà cung cấp; `repository/` truy vấn dữ liệu; `entity/` ánh xạ dữ liệu nhà cung cấp; `dto/` định nghĩa dữ liệu trao đổi. |
| `product/` | Quản lý thông tin sản phẩm, tìm kiếm và lọc. `controller/` nhận yêu cầu tra cứu; `service/` xử lý tiêu chí tìm kiếm và nghiệp vụ sản phẩm; `repository/` truy vấn dữ liệu; `entity/` mô tả sản phẩm; `dto/` chứa bộ lọc và dữ liệu trả về. |
| `cart/` | Lưu nhu cầu mua sắm của khách hàng. `controller/` nhận thao tác thêm, sửa, xóa và xem giỏ; `service/` xử lý quy tắc giỏ hàng; `repository/` lưu và đọc giỏ; `entity/` mô tả giỏ và mục trong giỏ; `dto/` chứa dữ liệu thao tác và hiển thị. |
| `tracking/` | Ghi nhận hành vi khách hàng. `controller/` nhận sự kiện và xử lý yêu cầu chuyển hướng liên kết mua; `service/` kiểm tra, chuẩn hóa và điều phối ghi nhận sự kiện; `repository/` lưu và truy vấn sự kiện; `entity/` mô tả bản ghi hành vi; `dto/` định nghĩa payload sự kiện. |
| `conversion/` | Ghi nhận giao dịch phát sinh tại nhà cung cấp. `controller/` nhận thông báo xác nhận giao dịch; `service/` xác minh, đối chiếu và xử lý ghi nhận trùng; `repository/` lưu và tra cứu giao dịch; `entity/` mô tả bản ghi giao dịch; `dto/` chứa dữ liệu thông báo và kết quả xử lý. |
| `recommendation/` | Nhận nhu cầu và hiển thị đề xuất nhà cung cấp. `controller/` nhận yêu cầu đề xuất; `service/` chuẩn bị dữ liệu, gọi tích hợp AI và xử lý kết quả; `dto/` mô tả nhu cầu đầu vào và kết quả đề xuất. |
| `chatbot/` | Phục vụ hội thoại với AI. `controller/` nhận tin nhắn và trả phản hồi; `service/` điều phối hội thoại và gọi tích hợp AI; `dto/` định nghĩa tin nhắn, ngữ cảnh và dữ liệu phản hồi. |

Giỏ hàng trong cấu trúc này phục vụ lưu nhu cầu mua sắm. `conversion/` ghi nhận giao dịch xảy ra tại nhà cung cấp; việc có hai mô-đun này chưa đồng nghĩa website đã có chức năng thanh toán hoặc quản lý đơn hàng nội bộ.

### Kết nối hệ thống bên ngoài

| Thư mục | Trách nhiệm |
| --- | --- |
| `integration/` | Tập trung mã giao tiếp với các hệ thống bên ngoài để các service nghiệp vụ dùng lại. |
| `integration/ai/` | Nhóm tích hợp hệ thống AI của Minh Khôi. |
| `integration/ai/client/` | Gửi yêu cầu tới API AI, xử lý kết nối, timeout và lỗi theo hợp đồng API. |
| `integration/ai/dto/` | Định nghĩa request/response riêng của API AI và hỗ trợ chuyển đổi sang dữ liệu nghiệp vụ website. |
| `integration/lakehouse/` | Nhóm tích hợp hệ thống DE/lakehouse của Nguyên. |
| `integration/lakehouse/client/` | Thực hiện giao tiếp kỹ thuật với hệ thống DE theo giao thức đã thống nhất. |
| `integration/lakehouse/dto/` | Định nghĩa dữ liệu gửi và nhận với hệ thống DE. |
| `integration/supplier/` | Nhóm tích hợp API của nhà cung cấp nếu có. |
| `integration/supplier/client/` | Gọi API nhà cung cấp và xử lý phản hồi hoặc lỗi kết nối. |
| `integration/supplier/dto/` | Định nghĩa dữ liệu trao đổi với nhà cung cấp. |

### Đồng bộ dữ liệu

| Thư mục | Trách nhiệm |
| --- | --- |
| `sync/` | Điều phối đồng bộ dữ liệu website sang hệ thống DE. |
| `sync/scheduler/` | Kích hoạt tác vụ đồng bộ theo lịch định kỳ đã cấu hình. |
| `sync/service/` | Chọn dữ liệu cần gửi, chia lô nếu cần, gọi client DE, xử lý thử lại và cập nhật tiến độ. |
| `sync/repository/` | Đọc và ghi trạng thái, tiến độ hoặc các bản ghi phục vụ đồng bộ. |
| `sync/entity/` | Mô tả dữ liệu lưu trữ về trạng thái, mốc xử lý và tiến độ đồng bộ. |

`sync/` quyết định dữ liệu nào cần đồng bộ và thời điểm xử lý; `integration/lakehouse/` đảm nhiệm việc giao tiếp với hệ thống DE.

## Tài nguyên và giao diện

### Cấu hình ứng dụng

`src/main/resources/` chứa cấu hình, template, tài nguyên tĩnh và các script cơ sở dữ liệu được đóng gói cùng ứng dụng.

| Tệp | Mục đích |
| --- | --- |
| `application.yml` | Cấu hình chung cho ứng dụng. |
| `application-dev.yml` | Cấu hình riêng khi kích hoạt profile `dev`, phục vụ phát triển. |
| `application-prod.yml` | Cấu hình riêng khi kích hoạt profile `prod`, phục vụ triển khai. Thông tin bí mật cần lấy từ môi trường hoặc hệ thống quản lý bí mật. |

### Template Thymeleaf

Các đường dẫn sau nằm trong `src/main/resources/`.

| Thư mục | Trách nhiệm và tệp giao diện |
| --- | --- |
| `templates/` | Chứa HTML Thymeleaf được xử lý phía máy chủ trước khi trả cho trình duyệt. |
| `templates/fragments/` | Thành phần giao diện dùng lại: `head.html` chứa metadata và khai báo tài nguyên; `header.html` chứa phần đầu trang và điều hướng; `footer.html` chứa chân trang; `chatbot-widget.html` chứa khung tương tác chatbot. |
| `templates/home/` | `index.html` hiển thị trang chủ. |
| `templates/auth/` | `login.html` và `register.html` hiển thị biểu mẫu đăng nhập, đăng ký. |
| `templates/user/` | `profile.html` hiển thị và hỗ trợ cập nhật hồ sơ khách hàng. |
| `templates/supplier/` | `list.html`, `detail.html`, `compare.html` phục vụ danh sách, chi tiết và so sánh nhà cung cấp. |
| `templates/product/` | `list.html` và `detail.html` hiển thị danh sách, kết quả tìm kiếm/lọc và chi tiết sản phẩm. |
| `templates/cart/` | `index.html` hiển thị giỏ hàng và các thao tác thay đổi nhu cầu mua sắm. |
| `templates/recommendation/` | `request.html` nhận nhu cầu đề xuất; `results.html` hiển thị kết quả đề xuất nhà cung cấp. |
| `templates/error/` | `404.html` hiển thị lỗi không tìm thấy; `500.html` hiển thị lỗi máy chủ. |

### Tài nguyên tĩnh

| Thư mục | Trách nhiệm |
| --- | --- |
| `static/` | Chứa tài nguyên được phục vụ trực tiếp cho trình duyệt. |
| `static/css/` | Chứa stylesheet; `main.css` định nghĩa kiểu nền tảng và quy tắc dùng chung. |
| `static/css/components/` | Chứa CSS cho thành phần tái sử dụng như nút, thẻ sản phẩm, thanh điều hướng và khung chat. |
| `static/css/pages/` | Chứa CSS riêng cho từng trang hoặc nhóm chức năng. |
| `static/js/` | Chứa JavaScript xử lý tương tác phía trình duyệt. |
| `static/images/` | Chứa tài nguyên ảnh tĩnh của giao diện như logo, biểu tượng và ảnh mặc định. |
| `static/fonts/` | Chứa các tệp phông chữ được phục vụ cùng website. |

Trong `static/js/`, `main.js` xử lý tương tác chung; `cart.js` xử lý thao tác giỏ hàng; `tracking.js` ghi sự kiện hành vi vào `localStorage` và dựng lại lịch sử cho trang cá nhân (chưa gửi lên máy chủ, xem `docs/tracking-events.md`); `chatbot.js` điều khiển widget hội thoại và trả lời theo kịch bản soạn sẵn; `recommendation.js` thêm mức ngân sách gợi ý cho biểu mẫu và đổi thứ tự danh sách kết quả ngay trên trang.

### Migration cơ sở dữ liệu

| Thư mục | Trách nhiệm |
| --- | --- |
| `db/` | Nhóm tài nguyên liên quan đến cơ sở dữ liệu. |
| `db/migration/` | Chứa các script SQL quản lý phiên bản schema bằng Flyway khi dependency và cấu hình Flyway được bổ sung. `V1__init_schema.sql` dành cho phiên bản khởi tạo schema. |

Khi một migration đã được áp dụng ở môi trường dùng chung, thay đổi schema tiếp theo nên được đưa vào migration phiên bản mới để giữ lịch sử nhất quán.

## Kiểm thử

| Đường dẫn | Trách nhiệm |
| --- | --- |
| `src/test/` | Chứa mã và tài nguyên kiểm thử, tách khỏi mã chạy chính. |
| `src/test/java/` | Chứa các lớp kiểm thử Java. |
| `src/test/java/vn/nhom05/smartstore/` | Package gốc của kiểm thử, tương ứng với package ứng dụng; các cấp `vn/` và `nhom05/` giữ cùng không gian tên với mã chính. |
| `src/test/java/vn/nhom05/smartstore/cart/` | Kiểm thử nghiệp vụ và API giỏ hàng, ví dụ thêm, cập nhật, xóa mục và kiểm tra dữ liệu không hợp lệ. |
| `src/test/java/vn/nhom05/smartstore/tracking/` | Kiểm thử tiếp nhận, lưu sự kiện và chuyển hướng liên kết mua. |
| `src/test/java/vn/nhom05/smartstore/conversion/` | Kiểm thử xác nhận giao dịch, đối chiếu và chống ghi nhận trùng. |
| `src/test/java/vn/nhom05/smartstore/sync/` | Kiểm thử chọn dữ liệu đồng bộ, cập nhật tiến độ, xử lý lỗi và thử lại. |
| `src/test/resources/` | Chứa cấu hình và dữ liệu phục vụ kiểm thử. `application-test.yml` dành cho cấu hình khi kích hoạt profile `test`, giúp tách môi trường kiểm thử khỏi dữ liệu thật. |

## Quy ước đặt mã nguồn

- Đặt mã theo mô-đun nghiệp vụ trước, sau đó chọn tầng `controller`, `service`, `repository`, `entity` hoặc `dto` phù hợp.
- Đặt mã gọi hệ thống bên ngoài trong `integration/`; service nghiệp vụ gọi lại các client này.
- Chỉ đưa thành phần dùng chung vào `common/` khi có nhu cầu tái sử dụng rõ ràng.
- Đặt giao diện trong `templates/`, CSS/JavaScript/ảnh/phông chữ trong `static/` và thay đổi schema trong `db/migration/`.
- Cập nhật `docs/` khi thay đổi kiến trúc, mô hình dữ liệu, hợp đồng API hoặc cấu trúc sự kiện.
- Không lưu mật khẩu, token, khóa API hay tệp cấu hình chứa bí mật trong Git.
