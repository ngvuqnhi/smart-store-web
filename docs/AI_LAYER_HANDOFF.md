# Tài liệu tổng hợp thiết kế lớp AI

## 1. Mục đích tài liệu

Tài liệu này tổng hợp những nội dung đã thảo luận và thống nhất về lớp AI của hệ thống đề xuất thiết bị CNTT. Mục tiêu là giúp các thành viên:

- hiểu thống nhất vai trò của từng khối AI;
- biết thứ tự triển khai và phạm vi MVP;
- phân biệt rõ trách nhiệm giữa AI/Application và Data Engineering;
- tiếp tục công việc ở một phiên làm việc mới mà không phải xây dựng lại bối cảnh;
- tránh triển khai quá sớm các thành phần chưa có đủ dữ liệu.

Đây là tài liệu thiết kế và bàn giao bối cảnh, không phải đặc tả data contract cuối cùng.

> **Lưu ý quan trọng về dữ liệu:** nhóm chưa chốt data contract với Data Engineering. Tên bảng, tên cột, kiểu dữ liệu và cấu trúc JSON/CSV xuất hiện trong notebook hoặc tài liệu này chỉ là ví dụ phục vụ thiết kế và thử nghiệm. Không được xem chúng là cam kết rằng hệ thống chính thức sẽ sử dụng chính xác các bảng hoặc trường đó.

---

## 2. Mục tiêu của lớp AI

Lớp AI giúp người dùng tìm và so sánh thiết bị CNTT phù hợp với nhu cầu, ngân sách và các điều kiện bắt buộc. Hệ thống cần trả về kết quả có thể giải thích và kiểm chứng, thay vì chỉ tạo một câu trả lời tự nhiên.

Một kết quả đề xuất hoàn chỉnh nên bao gồm:

- danh sách Top-K sản phẩm;
- điểm phù hợp tổng thể;
- các điểm thành phần dùng để xếp hạng;
- lý do sản phẩm được đề xuất;
- các điểm đánh đổi;
- cảnh báo về dữ liệu thiếu hoặc dữ liệu cũ;
- thông tin offer/nguồn cung khi dữ liệu sẵn có;
- nguồn hoặc tài liệu dùng để kiểm chứng thông tin.

LLM không phải thành phần trực tiếp quyết định sản phẩm nào đứng đầu. Quyết định xếp hạng thuộc về Hybrid Recommendation System dựa trên dữ liệu có cấu trúc và các quy tắc có thể kiểm tra.

---

## 3. Phạm vi đã thống nhất

Hệ thống AI được chia thành bốn khối chính:

1. **Chatbot LLM:** giao tiếp với người dùng, trích xuất intent, phát hiện thông tin còn thiếu và tạo yêu cầu có cấu trúc.
2. **Hybrid Recommendation System:** lọc ứng viên, chấm điểm, xếp hạng và giải thích kết quả.
3. **RAG:** truy xuất tài liệu liên quan để bổ sung bằng chứng, thông số, bảo hành hoặc chính sách.
4. **Response Generation:** kết hợp kết quả recommender và evidence từ RAG để diễn đạt câu trả lời cuối cùng.

Thứ tự triển khai đã chốt:

1. Hybrid Recommendation System cho cold-start.
2. Đánh giá và ổn định recommendation pipeline.
3. Chatbot LLM để trích xuất intent thành request có cấu trúc.
4. RAG để bổ sung thông tin có nguồn.
5. Cá nhân hóa và Collaborative Filtering khi đã có đủ dữ liệu hành vi thực tế.

---

## 4. Kiến trúc tổng thể

```mermaid
flowchart LR
    subgraph CHAT["1. CHATBOT LLM"]
        direction TB
        U([Người dùng])
        UI[Chatbot UI]
        INTENT[LLM trích xuất Intent]
        CHECK{Thông tin<br/>đã đầy đủ?}
        ASK[Hỏi bổ sung]
        REQ[Recommendation Request]

        U --> UI --> INTENT --> CHECK
        CHECK -- Chưa đủ --> ASK --> U
        CHECK -- Đầy đủ --> REQ
    end

    subgraph HYBRID["2. HYBRID RECOMMENDATION SYSTEM"]
        direction LR

        subgraph CANDIDATE["Candidate Generation"]
            direction TB
            CAT[Category Retrieval]
            POOL[Candidate Pool]
            CAT --> POOL
        end

        subgraph FILTER["Rule-based Filtering"]
            direction TB
            HF[Điều kiện bắt buộc]
            VALID[Valid Candidates]
            HF --> VALID
        end

        subgraph SCORE["Hybrid Scoring"]
            direction TB
            CB[Content-based Score]
            BD[Business / Data Score]
            READY{Đủ dữ liệu<br/>người dùng?}
            COLD[Cold-start<br/>CF Weight = 0]
            CF[Collaborative Filtering]
            HR[Dynamic Hybrid Ranker]

            CB --> HR
            BD --> HR
            READY -- Chưa đủ --> COLD
            COLD -. Content-based only .-> HR
            READY -- Đã đủ --> CF
            CF -. CF Score .-> HR
        end

        TOP[Top-K Recommendations]
        EXP[Điểm + Lý do + Đánh đổi<br/>Cảnh báo + Nguồn]

        CANDIDATE --> FILTER
        VALID --> CB
        VALID --> BD
        HR --> TOP --> EXP
    end

    subgraph DATA["3. DATA / GOLD LAYER"]
        direction TB
        PRODUCT[(Product data)]
        OFFER[(Offer data)]
        DOCUMENT[(Document data)]
        EVENT[(User interaction data)]
        PROFILE[(Derived user profile)]
    end

    subgraph RAG["4. RAG LAYER"]
        direction TB
        RQ[Build RAG Query]
        VDB[(Vector Database)]
        EVI[Retrieved Evidence]
        RQ --> VDB --> EVI
    end

    subgraph OUTPUT["5. OUTPUT / USER RESPONSE"]
        direction TB
        RES[Response Generation]
        DISPLAY[Display Recommendations<br/>with Reasoning]
        RES --> DISPLAY
    end

    CHAT --> HYBRID
    DATA --> HYBRID
    DATA --> RAG
    RAG --> OUTPUT
    HYBRID --> OUTPUT

    EVENT -. Interaction Data .-> READY
    PROFILE -. User Preferences .-> CB
```

Sơ đồ dùng các tên dữ liệu ở mức khái niệm. Cấu trúc vật lý và data contract sẽ được thống nhất riêng với nhóm DE.

---

## 5. Hybrid Recommendation System

### 5.1 Ý nghĩa của “Hybrid”

Trong giai đoạn đầu, Hybrid Recommendation System kết hợp:

- **Rule-based filtering:** loại bỏ sản phẩm vi phạm điều kiện bắt buộc.
- **Content-based recommendation:** đánh giá độ phù hợp dựa trên thuộc tính của sản phẩm và nhu cầu hiện tại.
- **Business/data scoring:** bổ sung các tín hiệu như giá, khả dụng, độ mới và độ tin cậy dữ liệu.

Khi đủ dữ liệu hành vi, hệ thống bổ sung:

- **Collaborative Filtering:** học từ tương tác user–item để tạo CF score.

Như vậy, “Hybrid” không có nghĩa là phải dùng Collaborative Filtering ngay từ ngày đầu. Trong cold-start, trọng số CF bằng 0.

### 5.2 Candidate Generation

MVP lấy ứng viên dựa trên category hoặc phạm vi sản phẩm đã xác định. Candidate Generation chưa cần semantic retrieval hoặc vector search.

Ví dụ về trách nhiệm của bước này:

- lấy các sản phẩm thuộc category phù hợp;
- loại sản phẩm không còn được hệ thống hỗ trợ;
- tạo candidate pool đủ nhỏ để thực hiện filtering và scoring.

Semantic retrieval có thể được nghiên cứu sau nếu catalog lớn hoặc truy vấn không thể ánh xạ tốt vào taxonomy. Nó không phải yêu cầu bắt buộc của recommender MVP.

### 5.3 Rule-based Filtering

Rule-based filtering xử lý các hard constraints. Một sản phẩm vi phạm hard constraint phải bị loại trước khi chấm điểm.

Các ví dụ mang tính khái niệm:

- đúng category;
- không vượt ngân sách tối đa;
- đạt RAM hoặc dung lượng tối thiểu;
- có loại GPU/chuẩn kết nối/kích thước theo yêu cầu;
- thỏa điều kiện tình trạng sản phẩm hoặc khả dụng nếu người dùng yêu cầu.

Phải phân biệt:

- **Hard constraint:** bắt buộc, dùng để lọc.
- **Preference:** mong muốn, dùng để tăng/giảm điểm.
- **Trade-off:** có thể đánh đổi và cần giải thích cho người dùng.

### 5.4 Content-based Scoring

Content-based scoring so sánh nhu cầu hiện tại với thuộc tính của từng candidate. Đây là thành phần recommendation chính trong cold-start.

Các nhóm tín hiệu có thể gồm:

- specification fit;
- use-case fit;
- preference fit trong phiên hiện tại;
- mức phù hợp về hiệu năng, di động, pin, màn hình hoặc thương hiệu.

Ví dụ:

- gaming ưu tiên GPU phù hợp;
- programming ưu tiên RAM, CPU và storage;
- nhu cầu di chuyển ưu tiên trọng lượng và pin;
- đồ họa ưu tiên GPU, RAM và đặc tính màn hình.

Chi tiết feature phụ thuộc category. Không nên dùng một công thức thuộc tính giống hệt nhau cho laptop, SSD, RAM và màn hình.

### 5.5 Business/Data Scoring

Business/Data score bổ sung các tín hiệu không chỉ nằm trong thông số kỹ thuật:

- mức phù hợp với ngân sách;
- giá/offer tốt nhất theo quy tắc được thống nhất;
- tình trạng khả dụng;
- độ mới của dữ liệu;
- độ đầy đủ của dữ liệu;
- độ tin cậy hoặc khả năng kiểm chứng của nguồn.

Hệ thống phải tách biệt “sản phẩm phù hợp” và “dữ liệu đáng tin”. Một sản phẩm có cấu hình phù hợp nhưng offer cũ hoặc thiếu nguồn cần nhận cảnh báo hoặc data confidence thấp.

### 5.6 Dynamic Hybrid Ranker

Ranker kết hợp các điểm thành phần thành final score. Trọng số hiện tại chỉ là baseline để thử nghiệm, không phải cấu hình cuối cùng.

Ví dụ cold-start:

```text
final_score =
    w_content × content_score
  + w_business × business_data_score
  + 0 × collaborative_score
```

Ví dụ khi đủ dữ liệu hành vi:

```text
final_score =
    w_content × content_score
  + w_business × business_data_score
  + w_cf × collaborative_score
```

Các trọng số phải được version hóa, đánh giá và điều chỉnh bằng test/evaluation thay vì chọn tùy ý rồi coi là cố định.

### 5.7 Collaborative Filtering

CF được thiết kế sẵn trong kiến trúc nhưng chỉ kích hoạt khi dữ liệu đạt điều kiện tối thiểu.

Không nên quyết định “đủ dữ liệu” chỉ dựa vào thời gian vận hành. Cần kiểm tra:

- số lượng người dùng có tương tác;
- số lượng sản phẩm có tương tác;
- số tương tác trung bình trên user và item;
- độ thưa của ma trận user–item;
- mức phủ của catalog;
- chất lượng CF trên validation/test;
- CF có cải thiện so với baseline content-based hay không.

Các event có thể mang cường độ tín hiệu khác nhau. Ví dụ, purchase/save/compare thường mạnh hơn view. Trọng số event chưa được chốt và phải được kiểm thử.

Ứng viên mô hình về sau có thể là implicit ALS, LightFM hoặc một phương pháp phù hợp khác. Việc chọn model chỉ thực hiện sau khi hiểu dữ liệu hành vi thực tế.

---

## 6. Chiến lược cold-start

### 6.1 User cold-start

Vì dự án mới hoàn toàn, hệ thống ban đầu không có lịch sử cá nhân. Recommender sử dụng:

- yêu cầu hiện tại;
- hard constraints;
- preference người dùng khai báo trong phiên;
- thuộc tính sản phẩm;
- dữ liệu giá, khả dụng và chất lượng dữ liệu nếu có.

Hệ thống không được tự suy đoán sở thích cá nhân mà người dùng chưa cung cấp.

### 6.2 Item cold-start

Sản phẩm mới vẫn có thể được đề xuất nếu có metadata đủ dùng cho content-based scoring. Đây là lợi thế quan trọng của content-based recommendation.

### 6.3 Chuyển sang warm-start

Khi hệ thống thu thập đủ event, có thể xây derived user profile và CF score. Việc chuyển chế độ phải có data-readiness gate và có thể rollback về content-based nếu CF không đủ tin cậy.

---

## 7. Chatbot LLM

Chatbot LLM là lớp giao tiếp, không phải recommender.

Các trách nhiệm chính:

- hiểu câu hỏi tự nhiên;
- trích xuất category, ngân sách, constraints, use case và preferences;
- phân biệt hard constraint với preference;
- phát hiện mâu thuẫn hoặc thông tin thiếu;
- hỏi bổ sung khi cần;
- tạo Recommendation Request theo schema đã thống nhất;
- diễn đạt kết quả cuối cùng dựa trên output có cấu trúc.

LLM không được:

- tự bịa giá hoặc tồn kho;
- tự quyết định ranking không qua recommender;
- tự khẳng định bảo hành, giao hàng hoặc compatibility khi không có evidence;
- âm thầm điền thông tin còn thiếu bằng giả định không được thông báo.

Trong giai đoạn phát triển recommender, request có thể được tạo thủ công dưới dạng dictionary/JSON. Sau đó LLM sẽ thay thế lớp nhập thủ công nhưng giữ nguyên interface logic.

Ví dụ request khái niệm, chưa phải schema chính thức:

```json
{
  "category": "laptop",
  "budget": {"max": 25000000, "currency": "VND"},
  "constraints": {
    "ram_min_gb": 16,
    "storage_min_gb": 512
  },
  "use_cases": ["programming", "gaming"],
  "priorities": {
    "performance": 0.8,
    "portability": 0.4
  }
}
```

---

## 8. RAG

RAG được triển khai sau khi recommender hoạt động ổn định. RAG không thay thế bảng dữ liệu có cấu trúc và không thực hiện ranking.

RAG dùng cho:

- datasheet và catalogue;
- hướng dẫn kỹ thuật;
- chính sách bảo hành hoặc đổi trả;
- tài liệu tương thích;
- giải thích hoặc so sánh dựa trên evidence.

Luồng dự kiến:

1. Hybrid Recommender trả về Top-K product IDs và score explanation.
2. Hệ thống xây truy vấn RAG cho các sản phẩm đã chọn.
3. Vector database trả về evidence liên quan.
4. Response generator kết hợp structured recommendation với evidence.
5. Câu trả lời cuối cùng chứa nguồn và cảnh báo khi thông tin chưa được tìm thấy.

Semantic retrieval/vector search ở MVP thuộc khối RAG. Nó chưa phải thành phần bắt buộc của Candidate Generation trong Hybrid Recommender.

---

## 9. Interface logic giữa các khối

Các interface dưới đây mô tả nhu cầu trao đổi thông tin, không phải data contract vật lý đã chốt.

### 9.1 Input của recommender

Recommender cần nhận về mặt logic:

- category;
- constraints bắt buộc;
- preferences;
- use cases;
- ngân sách và currency khi có;
- user/session context khi có và được phép sử dụng.

### 9.2 Dữ liệu recommender cần sử dụng

Ở mức khái niệm:

- product identity và category;
- các thuộc tính kỹ thuật cần cho từng category;
- offer/price/availability và thời điểm ghi nhận nếu có;
- thông tin nguồn và chỉ báo chất lượng dữ liệu;
- event người dùng khi bắt đầu làm personalization/CF;
- tài liệu phi cấu trúc cho RAG.

Tên bảng ví dụ như `product_master`, `supplier_offer`, `product_document`, `user_event` hoặc `user_profile` chỉ là working names. Chúng có thể được đổi, gộp, tách hoặc ánh xạ từ Gold layer sau khi hai nhóm chốt contract.

### 9.3 Output của recommender

Output logic nên gồm:

- product identifier;
- final score;
- các component score;
- rank;
- reasons;
- trade-offs;
- warnings;
- offer/source references nếu sẵn có;
- data confidence hoặc các tín hiệu tương đương.

Ví dụ output khái niệm:

```json
{
  "product_id": "LAP001",
  "rank": 1,
  "final_score": 87.4,
  "component_scores": {
    "content": 90.0,
    "business_data": 78.0,
    "collaborative": null
  },
  "reasons": ["Đáp ứng RAM tối thiểu", "Phù hợp nhu cầu lập trình"],
  "tradeoffs": ["Trọng lượng cao hơn lựa chọn thứ hai"],
  "warnings": ["Giá cần được xác nhận lại"],
  "sources": []
}
```

`collaborative: null` thể hiện CF chưa được kích hoạt, không có nghĩa là điểm bằng 0 về mặt nghiệp vụ.

---

## 10. Ranh giới trách nhiệm AI và Data Engineering

### Data Engineering

- thu thập dữ liệu từ API/crawler/file;
- xây Bronze/Silver/Gold hoặc kiến trúc dữ liệu tương đương;
- chuẩn hóa identifier và matching sản phẩm;
- quản lý lịch sử giá/tồn kho khi có;
- đảm bảo data quality, lineage và freshness;
- cung cấp data contract sau khi hai nhóm thống nhất.

### AI/Application

- định nghĩa nhu cầu dữ liệu ở mức logic;
- xây request schema cho recommender;
- triển khai rule-based filtering;
- triển khai content-based và hybrid scoring;
- tạo explanations, trade-offs và warnings;
- đánh giá recommendation quality;
- triển khai Chatbot LLM, RAG và response generation;
- triển khai personalization/CF khi đủ dữ liệu.

AI không nên tự đoán cấu trúc Gold data. DE cũng không nên chỉ cung cấp raw data mà thiếu định nghĩa, identifier, thời điểm cập nhật và thông tin chất lượng.

---

## 11. Đánh giá hệ thống

### 11.1 Rule-based filtering

- tỷ lệ loại đúng sản phẩm vi phạm hard constraint;
- không để sản phẩm vượt ngân sách lọt qua khi ngân sách là bắt buộc;
- kiểm thử trường hợp không có candidate;
- kiểm thử missing/null/invalid values.

### 11.2 Content-based ranking

- Hit@K;
- Precision@K;
- Recall@K khi có tập relevant đủ rõ;
- NDCG@K khi có thứ tự relevance;
- scenario-based evaluation do nhóm gán nhãn thủ công.

### 11.3 Explainability và data grounding

- mỗi reason phải xuất phát từ feature thực sự được dùng;
- mọi giá/offer cần có nguồn và thời điểm nếu dữ liệu cung cấp;
- warning phải xuất hiện khi dữ liệu cũ, thiếu hoặc không chắc chắn;
- không tạo explanation mâu thuẫn với component score.

### 11.4 Chatbot intent extraction

- độ đúng category;
- độ đúng ngân sách/currency;
- độ đúng constraints và preferences;
- khả năng phát hiện missing information;
- tỷ lệ tạo request hợp lệ theo schema.

### 11.5 RAG

- context relevance;
- citation/source correctness;
- groundedness;
- khả năng nói rõ “không tìm thấy” thay vì bịa.

### 11.6 Collaborative Filtering

- so sánh với content-based baseline;
- Precision@K, Recall@K, NDCG@K hoặc MAP@K;
- coverage;
- mức cải thiện cho warm users;
- hiệu năng với user/item ít tương tác;
- kiểm tra popularity bias.

Kết quả 100% trên một bộ mock test nhỏ không chứng minh chất lượng thực tế. Mock data chỉ dùng để xác minh logic và luồng code.

---

## 12. Trạng thái prototype hiện tại

Notebook hiện tại:

`scripts/baseline-recommender-for-laptop.ipynb`

Prototype đang minh họa:

- mock catalog laptop;
- mock supplier offers;
- parser rule-based đơn giản;
- hard filtering;
- weighted scoring;
- Top-K recommendation;
- reasons, trade-offs và warnings;
- test scenario cơ bản;
- user profile giả lập để chứng minh khả năng mở rộng personalization.

Giới hạn hiện tại:

- dữ liệu đều là mock;
- parser chưa phải Chatbot LLM;
- data contract chưa chốt;
- scoring weights chưa được hiệu chỉnh bằng dữ liệu thực;
- personalization mock không đại diện cho production;
- chưa triển khai CF thực tế;
- chưa triển khai RAG;
- chưa có API/backend contract chính thức.

User profile mock chỉ phục vụ demo. Hệ thống chính thức phải hoạt động tốt khi không có profile.

---

## 13. Lộ trình triển khai chính thức

### Giai đoạn 1 — Hybrid Recommender cold-start

1. Chốt request schema nội bộ của AI.
2. Tách logic khỏi notebook thành các hàm/module kiểm thử được.
3. Xây rule-based filtering theo category.
4. Xây content features và use-case mapping theo category.
5. Xây business/data scoring.
6. Xây Dynamic Hybrid Ranker với CF weight bằng 0.
7. Chuẩn hóa output explanations/warnings.
8. Tạo scenario test và baseline metrics.

### Giai đoạn 2 — Tích hợp dữ liệu Gold

1. Họp với DE để chốt data contract.
2. Viết adapter từ Gold data sang internal feature model.
3. Không để scoring code phụ thuộc trực tiếp vào tên cột nguồn.
4. Thêm validation cho schema, null, freshness và identifier.
5. Chạy lại toàn bộ evaluation trên snapshot thực.

### Giai đoạn 3 — Chatbot LLM

1. Định nghĩa schema intent/request.
2. Triển khai structured output.
3. Thêm clarification flow.
4. Kiểm thử tiếng Việt và các cách diễn đạt ngân sách/thông số.
5. Kết nối LLM request với recommender API.

### Giai đoạn 4 — RAG

1. Chốt loại tài liệu và metadata.
2. Chunking và indexing.
3. Retrieval theo Top-K product IDs.
4. Grounded response với source.
5. Đánh giá citation correctness và hallucination.

### Giai đoạn 5 — Personalization và CF

1. Chốt event taxonomy.
2. Thu thập event hợp lệ và có consent phù hợp.
3. Xây data-readiness report.
4. Tạo interaction matrix và baseline CF.
5. Offline evaluation so với content-based.
6. Chỉ bật CF weight khi mô hình đạt tiêu chí chất lượng.
7. Theo dõi và rollback khi chất lượng giảm.

---

## 14. Những nội dung đã chốt và chưa chốt

### Đã chốt

- Hybrid Recommender được làm trước Chatbot LLM và RAG.
- MVP ưu tiên Rule-based + Content-based + Business/Data scoring.
- Không dùng CF khi chưa đủ dữ liệu người dùng.
- CF vẫn là thành phần của kiến trúc tương lai và được bơm vào Dynamic Hybrid Ranker khi đủ dữ liệu.
- LLM không trực tiếp quyết định ranking.
- RAG không thay thế structured data hoặc recommender.
- Recommendation phải giải thích được.
- Hệ thống phải hoạt động được trong cold-start.

### Chưa chốt

- data contract với DE;
- tên bảng và tên trường chính thức;
- category demo cuối cùng và feature schema cho từng category;
- công thức/trọng số production;
- định nghĩa data confidence;
- ngưỡng data readiness cho CF;
- loại CF model;
- embedding model/vector database cho RAG;
- LLM dùng trong production;
- API contract và hạ tầng triển khai.

---

## 15. Nguyên tắc bắt buộc

- Không để LLM bịa giá, tồn kho, bảo hành, thời gian giao hàng hoặc thông số.
- Không để soft score vượt qua hard constraint.
- Không dùng dữ liệu mock để kết luận chất lượng thực tế.
- Không coi các schema ví dụ là data contract chính thức.
- Mọi recommendation phải truy ngược được về feature và dữ liệu đã sử dụng.
- Tách product-fit khỏi data-confidence.
- Khi dữ liệu thiếu, phải cảnh báo thay vì tự điền.
- CF chỉ được kích hoạt sau data-readiness và evaluation.
- Mọi trọng số và model cần version hóa.
- Fine-tune LLM không phải yêu cầu của MVP.

---

## 16. Bối cảnh bàn giao cho phiên làm việc mới

Có thể sử dụng đoạn sau làm prompt mở đầu cho phiên mới:

> Chúng ta đang xây lớp AI cho hệ thống đề xuất thiết bị CNTT. Thiết kế đã được tổng hợp trong `procurement_data_pilot/docs/AI_LAYER_HANDOFF.md`. Hãy đọc toàn bộ tài liệu và kiểm tra notebook `procurement_data_pilot/scripts/baseline-recommender-for-laptop.ipynb` trước khi thay đổi code. Ưu tiên hiện tại là triển khai Hybrid Recommendation System cold-start gồm Rule-based Filtering, Content-based Scoring, Business/Data Scoring và Dynamic Hybrid Ranker với CF weight bằng 0. Collaborative Filtering sẽ được tích hợp sau khi đủ dữ liệu hành vi và vượt qua data-readiness/evaluation. Chatbot LLM và RAG triển khai sau recommender. Data contract với DE chưa chốt, vì vậy không được giả định các tên bảng/cột trong code mock là schema chính thức; hãy cô lập chúng bằng adapter/internal model.

---

## 17. Kết quả cuối cùng mong muốn

Lớp AI hoàn chỉnh nhận yêu cầu tự nhiên của người dùng và thực hiện:

```text
Natural-language request
→ LLM intent extraction và clarification
→ Structured recommendation request
→ Rule-based filtering
→ Content-based + Business/Data scoring
→ Collaborative score khi đủ dữ liệu
→ Dynamic Hybrid Ranking
→ Top-K có explanation
→ RAG evidence
→ Grounded response có nguồn
```

Kết quả phải hữu ích, có thể kiểm chứng, hoạt động được khi chưa có lịch sử người dùng và có khả năng cải thiện dần khi dữ liệu hành vi tăng lên.
