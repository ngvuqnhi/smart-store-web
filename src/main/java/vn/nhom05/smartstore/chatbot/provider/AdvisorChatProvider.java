package vn.nhom05.smartstore.chatbot.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import vn.nhom05.smartstore.chatbot.dto.AssistantDetails;
import vn.nhom05.smartstore.chatbot.dto.AssistantDetails.SuggestedProduct;
import vn.nhom05.smartstore.chatbot.dto.ChatMessage;
import vn.nhom05.smartstore.common.ApiException;

/**
 * Gọi Shopping Advisor API (FastAPI của nhóm AI) theo kiểu server-to-server. Bật khi có {@code app.ai.base-url}; nếu
 * không, dùng {@link NoAiChatProvider}.
 *
 * <p>Mỗi hội thoại của web gắn với một phiên AI; mã phiên, token và version lưu cùng hội thoại ({@link AiSessionStore},
 * V13) nên khởi động lại server vẫn chat tiếp được với AI. Token chỉ dùng phía server, không gửi xuống trình duyệt. AI
 * báo phiên không còn (401/404) thì mở phiên mới và ghi đè.
 *
 * <p>Mỗi lần gọi chờ tối đa {@code app.ai.timeout}; cả lượt (kể cả gửi lại, chờ AI bận) không quá hai lần mức đó, vẫn
 * dưới mức 10 phút trình duyệt chờ.
 */
@Component
@ConditionalOnExpression("'${app.ai.base-url:}' != ''")
public class AdvisorChatProvider implements ChatProvider {
    private static final Logger log = LoggerFactory.getLogger(AdvisorChatProvider.class);
    private static final String BUSY = "Trợ lý đang trả lời câu trước. Chờ một chút rồi gửi lại nhé.";
    private static final Duration DEFAULT_WAIT = Duration.ofSeconds(2);
    private static final Duration MAX_WAIT = Duration.ofSeconds(10);
    /** Số lần đọc lại phiên khi version đổi liên tục (lượt khác chen vào) trước khi báo bận. */
    private static final int MAX_REFRESHES = 2;
    /** Máy chủ AI gói miễn phí ngủ sau vài phút không dùng; đánh thức tối đa một lần mỗi khoảng này. */
    private static final long WARM_UP_EVERY = Duration.ofMinutes(1).toNanos();

    /** Phiên AI trong một lượt: đọc từ {@link AiSessionStore}, cập nhật theo AI trả về rồi ghi lại. */
    private static final class Session {
        String id;
        String token;
        long version;
    }

    /** Một tin nhắn của người dùng: cùng request_id cho mọi lần gửi lại, chung một hạn chót. */
    private record Turn(String requestId, String query, long deadline) {
        Duration remaining() {
            return Duration.ofNanos(deadline - System.nanoTime());
        }
    }

    private record Response(int status, JsonNode body, Duration retryAfter) {}

    private final URI base;
    private final Duration timeout;
    private final ObjectMapper json;
    private final HttpClient http;
    private final AiSessionStore store;
    private final AtomicLong lastWarmUp = new AtomicLong(System.nanoTime() - WARM_UP_EVERY);

    @Autowired
    public AdvisorChatProvider(
            @Value("${app.ai.base-url}") String baseUrl,
            @Value("${app.ai.timeout:200s}") Duration timeout,
            ObjectMapper json,
            AiSessionStore store) {
        this.base = URI.create(baseUrl.endsWith("/") ? baseUrl : baseUrl + "/");
        this.timeout = timeout;
        this.json = json;
        this.store = store;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public String modelVersion() {
        return "shopping-advisor-api";
    }

    /**
     * Gọi {@code GET /health} không chờ kết quả: máy chủ AI đang ngủ (khoảng 37 giây để khởi động) dậy trong lúc người
     * dùng gõ câu hỏi. Nhiều người mở trợ lý cùng lúc vẫn chỉ gọi một lần mỗi phút; lỗi thì bỏ qua.
     */
    @Override
    public void warmUp() {
        long now = System.nanoTime();
        long last = lastWarmUp.get();
        if (now - last < WARM_UP_EVERY || !lastWarmUp.compareAndSet(last, now)) return;
        HttpRequest request = HttpRequest.newBuilder(base.resolve("health"))
                .timeout(timeout)
                .header("Accept", "application/json")
                .GET()
                .build();
        http.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((response, error) -> {
            if (error != null) log.debug("Shopping Advisor /health lỗi: {}", error.toString());
            else if (response.statusCode() != 200)
                log.debug("Shopping Advisor /health trả HTTP {}", response.statusCode());
        });
    }

    @Override
    public Reply reply(UUID conversationId, String message) {
        // ChatService chỉ cho mỗi hội thoại một câu hỏi chờ AI, nên các lượt của cùng phiên không chạy chồng nhau.
        AiSessionStore.AiSession saved =
                conversationId == null ? null : store.aiSession(conversationId).orElse(null);
        Session session = new Session();
        if (saved != null) {
            session.id = saved.id();
            session.token = saved.token();
            session.version = saved.version();
        }
        // Một request_id cho cả tin nhắn: mọi lần gửi lại (hết giờ, 503, 409, mở lại phiên) dùng chung, để AI trả kết
        // quả đã lưu thay vì chạy model lần nữa hay ghi trùng lượt.
        Turn turn = new Turn(
                UUID.randomUUID().toString(),
                message,
                System.nanoTime() + timeout.multipliedBy(2).toNanos());
        try {
            if (session.id == null) open(session, turn);
            return send(session, turn);
        } finally {
            // Ghi cả khi lượt lỗi: phiên mới mở hay version đã đọc lại vẫn dùng được cho lượt sau.
            if (conversationId != null && session.id != null) save(conversationId, saved, session);
        }
    }

    private void save(UUID conversationId, AiSessionStore.AiSession saved, Session session) {
        var latest = new AiSessionStore.AiSession(session.id, session.token, session.version);
        if (latest.equals(saved)) return;
        try {
            store.saveAiSession(conversationId, latest);
        } catch (RuntimeException e) {
            // Không lưu được thì lượt sau mở phiên AI mới; câu trả lời của lượt này vẫn trả cho người dùng.
            log.warn("Không lưu được phiên AI của hội thoại: {}", e.toString());
        }
    }

    private void open(Session session, Turn turn) {
        // Không gửi mã tài khoản hay hồ sơ sở thích: AI chưa cá nhân hóa theo người dùng.
        Response created = call("POST", "sessions", null, null, turn);
        JsonNode body = created.body();
        if (created.status() != 201 || !body.hasNonNull("session_id") || !body.hasNonNull("session_token"))
            throw failure("tạo phiên", created.status());
        session.id = body.get("session_id").asText();
        session.token = body.get("session_token").asText();
        session.version = body.path("version").asLong(0);
    }

    private Reply send(Session session, Turn turn) {
        boolean reopened = false;
        int refreshes = 0;
        while (true) {
            Map<String, Object> payload = new HashMap<>();
            payload.put("request_id", turn.requestId());
            payload.put("expected_version", session.version);
            payload.put("query", turn.query());
            Response response = call("POST", "sessions/" + session.id + "/messages", session.token, payload, turn);
            switch (response.status()) {
                case 200, 502 -> {
                    JsonNode envelope = response.body();
                    if (envelope.has("version"))
                        session.version = envelope.get("version").asLong();
                    if (!envelope.path("response").isObject()) throw failure("gửi tin", response.status());
                    return toReply(envelope.get("response"));
                }
                case 401, 404 -> {
                    // Phiên AI hết hạn hoặc server AI đã xoá: mở phiên mới rồi gửi lại một lần.
                    if (reopened) throw failure("gửi tin", response.status());
                    open(session, turn);
                    reopened = true;
                }
                case 409 -> {
                    String code = response.body().path("code").asText("");
                    if ("request_id_reused".equals(code)) {
                        log.error("Shopping Advisor từ chối request_id đã dùng cho nội dung khác");
                        throw failure("gửi tin", response.status());
                    }
                    // session_busy, version_conflict, lease_superseded: đọc lại phiên lấy version mới nhất (không tự
                    // tăng). Phiên còn bận (thường là lượt trước web đã thôi chờ) thì đợi rồi gửi lại cùng request_id.
                    if (refresh(session, turn)) {
                        if (!pause(response.retryAfter(), turn)) throw new ApiException(HttpStatus.CONFLICT, BUSY);
                    } else if (++refreshes > MAX_REFRESHES) {
                        throw new ApiException(HttpStatus.CONFLICT, BUSY);
                    }
                }
                default -> throw failure("gửi tin", response.status());
            }
        }
    }

    /** Đọc lại phiên AI, cập nhật version; trả về {@code true} nếu AI còn đang xử lý một lượt. */
    private boolean refresh(Session session, Turn turn) {
        Response latest = call("GET", "sessions/" + session.id + "?after=0&limit=1", session.token, null, turn);
        if (latest.status() != 200) throw failure("đọc phiên", latest.status());
        session.version = latest.body().path("version").asLong(session.version);
        return latest.body().path("busy").asBoolean(false);
    }

    /**
     * Gọi API, gửi lại y nguyên nội dung (cùng request_id) khi lỗi mạng hay hết thời gian chờ (một lần) và khi AI trả 503
     * (đang khởi động, còn xử lý cùng request_id, lỗi tạm): chờ theo Retry-After, trong hạn của lượt.
     */
    private Response call(String method, String path, String token, Object payload, Turn turn) {
        boolean networkRetried = false;
        while (true) {
            Duration remaining = turn.remaining();
            if (remaining.isNegative() || remaining.isZero()) {
                log.warn("Shopping Advisor {} {}: hết thời gian chờ của lượt", method, safePath(path));
                throw new ApiException(HttpStatus.BAD_GATEWAY, ChatMessage.UNAVAILABLE);
            }
            try {
                HttpRequest.Builder request = HttpRequest.newBuilder(base.resolve(path))
                        .timeout(remaining.compareTo(timeout) < 0 ? remaining : timeout)
                        .header("Accept", "application/json");
                if (token != null) request.header("Authorization", "Bearer " + token);
                if (payload != null) {
                    request.header("Content-Type", "application/json")
                            .method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)));
                } else {
                    request.method(method, HttpRequest.BodyPublishers.noBody());
                }
                HttpResponse<String> response =
                        http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                Response result = new Response(
                        response.statusCode(),
                        parse(response.body()),
                        response.headers()
                                .firstValue("Retry-After")
                                .map(AdvisorChatProvider::seconds)
                                .orElse(null));
                if (result.status() != 503 || !pause(result.retryAfter(), turn)) return result;
            } catch (IOException e) {
                if (networkRetried) {
                    log.warn("Shopping Advisor {} {} lỗi mạng lần hai: {}", method, safePath(path), e.toString());
                    throw new ApiException(HttpStatus.BAD_GATEWAY, ChatMessage.UNAVAILABLE);
                }
                networkRetried = true;
                log.warn("Shopping Advisor {} {} lỗi mạng, thử lại: {}", method, safePath(path), e.toString());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ApiException(HttpStatus.BAD_GATEWAY, ChatMessage.UNAVAILABLE);
            }
        }
    }

    /** Chờ theo Retry-After (mặc định 2s, tối đa 10s); {@code false} nếu chờ xong sẽ quá hạn của lượt. */
    private static boolean pause(Duration retryAfter, Turn turn) {
        Duration wait = retryAfter == null ? DEFAULT_WAIT : retryAfter.compareTo(MAX_WAIT) > 0 ? MAX_WAIT : retryAfter;
        if (turn.remaining().compareTo(wait) <= 0) return false;
        try {
            Thread.sleep(wait);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(HttpStatus.BAD_GATEWAY, ChatMessage.UNAVAILABLE);
        }
    }

    private static Duration seconds(String header) {
        try {
            long value = Long.parseLong(header.strip());
            return value < 0 ? null : Duration.ofSeconds(value);
        } catch (NumberFormatException e) {
            return null; // dạng ngày giờ HTTP: dùng mức chờ mặc định
        }
    }

    private JsonNode parse(String body) {
        try {
            return body == null || body.isBlank() ? json.nullNode() : json.readTree(body);
        } catch (IOException e) {
            return json.nullNode();
        }
    }

    private static ApiException failure(String action, int status) {
        log.warn("Shopping Advisor {} trả HTTP {}", action, status);
        return new ApiException(HttpStatus.BAD_GATEWAY, ChatMessage.UNAVAILABLE);
    }

    private static String safePath(String path) {
        return path.replaceAll("sessions/[^/?]+", "sessions/{id}");
    }

    /** Chỉ đọc các trường được phép hiển thị; bỏ qua metadata, tool_trace và mọi trường debug. */
    Reply toReply(JsonNode response) {
        String status = response.path("status").asText("");
        String answer = response.path("answer").asText("").strip();
        if ("source_unavailable".equals(status) || answer.isEmpty()) answer = ChatMessage.UNAVAILABLE;

        List<String> steps = new ArrayList<>();
        for (JsonNode step : response.path("progress")) {
            String label = step.path("label").asText("").strip();
            if (!label.isEmpty()) steps.add(label);
        }

        Map<String, JsonNode> selected = new HashMap<>();
        for (JsonNode pick : response.path("selected_products"))
            selected.put(pick.path("product_id").asText(), pick);

        // product_id của AI là khoá Gold, trùng gold_key của web; ChatService tra ra mã sản phẩm web.
        List<SuggestedProduct> products = new ArrayList<>();
        JsonNode table = response.path("product_table");
        if (table.isArray() && !table.isEmpty()) {
            for (JsonNode row : table) products.add(product(row, row, selected));
        } else {
            for (JsonNode card : response.path("product_cards")) {
                JsonNode offer = card.path("offer");
                products.add(product(card, merged(card.path("attributes"), offer), selected));
            }
        }
        return new Reply(answer, new AssistantDetails(status, steps, products));
    }

    private static JsonNode merged(JsonNode attributes, JsonNode offer) {
        ObjectNode node = JsonNodeFactory.instance.objectNode();
        if (attributes instanceof ObjectNode values) node.setAll(values);
        if (offer instanceof ObjectNode values) node.setAll(values);
        return node;
    }

    private static SuggestedProduct product(JsonNode identity, JsonNode facts, Map<String, JsonNode> selected) {
        String aiProductId = text(identity, "product_id");
        JsonNode pick = selected.get(identity.path("product_id").asText());
        List<String> specs = new ArrayList<>();
        String cpu = text(facts, "cpu");
        if (cpu == null) cpu = text(facts, "cpu_model");
        if (cpu != null) specs.add(cpu);
        if (facts.hasNonNull("ram_gb")) specs.add("RAM " + number(facts.get("ram_gb")) + " GB");
        if (facts.hasNonNull("storage_gb")) specs.add("Lưu trữ " + number(facts.get("storage_gb")) + " GB");
        if (facts.hasNonNull("display_size_inch")) specs.add(number(facts.get("display_size_inch")) + " inch");
        if (facts.hasNonNull("weight_kg")) specs.add(number(facts.get("weight_kg")) + " kg");
        List<String> limitations = new ArrayList<>();
        if (pick != null) for (JsonNode limit : pick.path("limitations")) limitations.add(limit.asText());
        return new SuggestedProduct(
                text(identity, "name"),
                text(identity, "brand"),
                facts.hasNonNull("price_vnd") && facts.get("price_vnd").isNumber()
                        ? facts.get("price_vnd").decimalValue()
                        : null,
                text(facts, "availability_status"),
                specs,
                pick == null ? null : text(pick, "reason"),
                limitations,
                aiProductId);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isValueNode()) return null;
        String text = value.asText().strip();
        return text.isEmpty() ? null : text;
    }

    private static String number(JsonNode value) {
        BigDecimal decimal = value.decimalValue().stripTrailingZeros();
        DecimalFormat format = new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.of("vi", "VN")));
        return format.format(decimal);
    }
}
