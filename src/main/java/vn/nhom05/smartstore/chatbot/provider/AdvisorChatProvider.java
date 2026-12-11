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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import vn.nhom05.smartstore.chatbot.dto.AssistantDetails;
import vn.nhom05.smartstore.chatbot.dto.AssistantDetails.SuggestedProduct;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.common.ExpiringCache;

/**
 * Gọi Shopping Advisor API (FastAPI của nhóm AI) theo kiểu server-to-server. Token phiên AI chỉ nằm trong bộ nhớ server,
 * không gửi xuống trình duyệt. Bật khi có {@code app.ai.base-url}; nếu không, dùng {@link SampleChatProvider}.
 *
 * <p>Phiên AI gắn với hội thoại của web và chỉ giữ tạm trong RAM: khởi động lại server hoặc để yên quá lâu thì lượt sau
 * mở phiên AI mới (AI mất ngữ cảnh các lượt trước).
 */
@Component
@Primary
@ConditionalOnExpression("'${app.ai.base-url:}' != ''")
public class AdvisorChatProvider implements ChatProvider {
    private static final Logger log = LoggerFactory.getLogger(AdvisorChatProvider.class);
    static final String UNAVAILABLE = "Trợ lý AI tạm thời chưa trả lời được. Bạn thử lại sau ít phút nhé.";
    private static final String BUSY = "Trợ lý đang trả lời câu trước. Chờ một chút rồi gửi lại nhé.";

    /** Trạng thái phiên AI của một hội thoại; mọi lượt của cùng hội thoại chạy tuần tự trên object này. */
    private static final class AiSession {
        String id;
        String token;
        long version;
        UUID subjectId;
    }

    private record Response(int status, JsonNode body) {}

    private final URI base;
    private final Duration timeout;
    private final ObjectMapper json;
    private final HttpClient http;
    private final ExpiringCache<UUID, AiSession> sessions = new ExpiringCache<>(Duration.ofHours(6), 10_000);

    @Autowired
    public AdvisorChatProvider(
            @Value("${app.ai.base-url}") String baseUrl,
            @Value("${app.ai.timeout:90s}") Duration timeout,
            ObjectMapper json) {
        this.base = URI.create(baseUrl.endsWith("/") ? baseUrl : baseUrl + "/");
        this.timeout = timeout;
        this.json = json;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public String modelVersion() {
        return "shopping-advisor-api";
    }

    @Override
    public Reply reply(UUID conversationId, String message) {
        return reply(null, conversationId, message);
    }

    @Override
    public Reply reply(UUID subjectId, UUID conversationId, String message) {
        AiSession session = conversationId == null
                ? new AiSession()
                : sessions.computeIfAbsent(conversationId, k -> new AiSession());
        synchronized (session) {
            if (subjectId != null) session.subjectId = subjectId;
            if (session.id == null) open(session);
            return send(session, message, true);
        }
    }

    private void open(AiSession session) {
        // subject_id: AI gọi GET /api/v1/internal/subjects/{subject_id}/explicit-profile của web để cá nhân hóa.
        Map<String, Object> payload =
                session.subjectId == null ? null : Map.of("subject_id", session.subjectId.toString());
        Response created = call("POST", "sessions", null, payload, null);
        JsonNode body = created.body();
        if (created.status() != 201 || !body.hasNonNull("session_id") || !body.hasNonNull("session_token"))
            throw failure("tạo phiên", created.status());
        session.id = body.get("session_id").asText();
        session.token = body.get("session_token").asText();
        session.version = body.path("version").asLong(0);
    }

    private Reply send(AiSession session, String message, boolean mayRecover) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("request_id", UUID.randomUUID().toString());
        payload.put("expected_version", session.version);
        payload.put("query", message);
        Response response = call("POST", "sessions/" + session.id + "/messages", session.token, payload, null);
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
                if (!mayRecover) throw failure("gửi tin", response.status());
                open(session);
                return send(session, message, false);
            }
            case 409 -> {
                // Không tự tăng version: đọc lại phiên để lấy version mới nhất.
                Response latest = call("GET", "sessions/" + session.id + "?after=0&limit=1", session.token, null, null);
                if (latest.status() != 200) throw failure("đọc phiên", latest.status());
                session.version = latest.body().path("version").asLong(session.version);
                if (latest.body().path("busy").asBoolean(false) || !mayRecover)
                    throw new ApiException(HttpStatus.CONFLICT, BUSY);
                return send(session, message, false);
            }
            default -> throw failure("gửi tin", response.status());
        }
    }

    /**
     * Gọi API; lỗi mạng, hết thời gian chờ hoặc 503 thì thử lại đúng một lần với cùng nội dung (cùng request_id), để AI
     * không chạy model lần nữa nếu lượt trước đã xử lý xong.
     */
    private Response call(String method, String path, String token, Object payload, Response previous) {
        try {
            HttpRequest.Builder request =
                    HttpRequest.newBuilder(base.resolve(path)).timeout(timeout).header("Accept", "application/json");
            if (token != null) request.header("Authorization", "Bearer " + token);
            if (payload != null) {
                request.header("Content-Type", "application/json")
                        .method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)));
            } else {
                request.method(method, HttpRequest.BodyPublishers.noBody());
            }
            HttpResponse<String> response =
                    http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            Response result = new Response(response.statusCode(), parse(response.body()));
            if (result.status() == 503 && previous == null) {
                Thread.sleep(1000);
                return call(method, path, token, payload, result);
            }
            return result;
        } catch (IOException e) {
            if (previous == null) {
                log.warn("Shopping Advisor {} {} lỗi mạng, thử lại: {}", method, safePath(path), e.toString());
                return call(method, path, token, payload, new Response(0, json.nullNode()));
            }
            log.warn("Shopping Advisor {} {} lỗi mạng lần hai: {}", method, safePath(path), e.toString());
            throw new ApiException(HttpStatus.BAD_GATEWAY, UNAVAILABLE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(HttpStatus.BAD_GATEWAY, UNAVAILABLE);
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
        return new ApiException(HttpStatus.BAD_GATEWAY, UNAVAILABLE);
    }

    private static String safePath(String path) {
        return path.replaceAll("sessions/[^/?]+", "sessions/{id}");
    }

    /** Chỉ đọc các trường được phép hiển thị; bỏ qua metadata, tool_trace và mọi trường debug. */
    Reply toReply(JsonNode response) {
        String status = response.path("status").asText("");
        String answer = response.path("answer").asText("").strip();
        if ("source_unavailable".equals(status) || answer.isEmpty()) answer = UNAVAILABLE;

        List<String> steps = new ArrayList<>();
        for (JsonNode step : response.path("progress")) {
            String label = step.path("label").asText("").strip();
            if (!label.isEmpty()) steps.add(label);
        }

        Map<String, JsonNode> selected = new HashMap<>();
        for (JsonNode pick : response.path("selected_products"))
            selected.put(pick.path("product_id").asText(), pick);

        // product_id và offer.listing_key của AI là khoá Gold, trùng gold_key của web; ChatService tra ra mã web.
        Map<String, String> listings = new HashMap<>();
        for (JsonNode card : response.path("product_cards")) {
            String listing = text(card.path("offer"), "listing_key");
            if (listing != null) listings.putIfAbsent(card.path("product_id").asText(), listing);
        }
        List<SuggestedProduct> products = new ArrayList<>();
        JsonNode table = response.path("product_table");
        if (table.isArray() && !table.isEmpty()) {
            for (JsonNode row : table) products.add(product(row, row, selected, listings));
        } else {
            for (JsonNode card : response.path("product_cards")) {
                JsonNode offer = card.path("offer");
                products.add(product(card, merged(card.path("attributes"), offer), selected, listings));
            }
        }
        return new Reply(answer, List.of(), new AssistantDetails(status, steps, products));
    }

    private static JsonNode merged(JsonNode attributes, JsonNode offer) {
        ObjectNode node = JsonNodeFactory.instance.objectNode();
        if (attributes instanceof ObjectNode values) node.setAll(values);
        if (offer instanceof ObjectNode values) node.setAll(values);
        return node;
    }

    private static SuggestedProduct product(
            JsonNode identity, JsonNode facts, Map<String, JsonNode> selected, Map<String, String> listings) {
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
                aiProductId,
                aiProductId == null ? null : listings.get(aiProductId),
                null,
                null);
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
