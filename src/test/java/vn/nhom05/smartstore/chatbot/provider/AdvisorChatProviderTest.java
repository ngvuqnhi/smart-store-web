package vn.nhom05.smartstore.chatbot.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import vn.nhom05.smartstore.common.ApiException;

class AdvisorChatProviderTest {
    record Seen(String method, String path, String authorization, JsonNode body) {}

    record Planned(int status, String body, long delayMs) {}

    private final ObjectMapper json = new ObjectMapper();
    private final List<Seen> seen = Collections.synchronizedList(new ArrayList<>());
    private final Deque<Planned> messageReplies = new ConcurrentLinkedDeque<>();
    private final Deque<Planned> sessionReads = new ConcurrentLinkedDeque<>();
    private int sessionsCreated;
    private HttpServer server;
    private AdvisorChatProvider provider;

    private static final String ENVELOPE =
            """
            {"request_id":"x","version":%d,"response":{
              "status":"recommended",
              "answer":"Có 1 mẫu phù hợp.",
              "progress":[{"step":"requirements","label":"Đã cập nhật yêu cầu","status":"completed"},
                          {"step":"answer","label":"Đã tổng hợp câu trả lời","status":"completed"}],
              "product_table":[{"product_id":"abc","name":"Laptop A 16GB","brand":"A","price_vnd":18299000,
                                "availability_status":"IN_STOCK","cpu":"Core i5 1235U","ram_gb":16,"storage_gb":512,
                                "display_size_inch":14,"weight_kg":1.08}],
              "selected_products":[{"product_id":"abc","reason":"Nhẹ, đủ RAM","limitations":["Hãng ít phổ biến"]}],
              "metadata":{"debug":{"secret":"x"}},
              "tool_trace":[{"raw":"không được lộ"}]
            }}
            """;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        provider = new AdvisorChatProvider(
                "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofMillis(800), json);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().toString();
        String method = exchange.getRequestMethod();
        byte[] raw = exchange.getRequestBody().readAllBytes();
        seen.add(new Seen(
                method,
                path,
                exchange.getRequestHeaders().getFirst("Authorization"),
                raw.length == 0 ? null : json.readTree(raw)));
        Planned reply;
        if (method.equals("POST") && path.equals("/sessions")) {
            sessionsCreated++;
            reply = new Planned(
                    201,
                    "{\"session_id\":\"s" + sessionsCreated + "\",\"session_token\":\"t" + sessionsCreated
                            + "\",\"version\":0}",
                    0);
        } else if (method.equals("POST") && path.endsWith("/messages")) {
            reply = messageReplies.isEmpty() ? new Planned(500, "{}", 0) : messageReplies.poll();
        } else if (method.equals("GET")) {
            reply = sessionReads.isEmpty() ? new Planned(500, "{}", 0) : sessionReads.poll();
        } else {
            reply = new Planned(404, "{}", 0);
        }
        if (reply.delayMs() > 0) {
            try {
                Thread.sleep(reply.delayMs());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(reply.status(), body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private List<Seen> messagePosts() {
        return seen.stream().filter(s -> s.path().endsWith("/messages")).toList();
    }

    @Test
    void keepsAiGoldKeysForCatalogLookupButNeverSendsThemToTheBrowser() throws Exception {
        String hashA = "a".repeat(64), listingA = "b".repeat(64);
        messageReplies.add(new Planned(
                200,
                """
                {"request_id":"x","version":1,"response":{"status":"recommended","answer":"Có 1 mẫu.",
                  "product_table":[{"product_id":"%s","name":"Laptop A","price_vnd":12190000}],
                  "product_cards":[{"product_id":"%s","name":"Laptop A","offer":{"listing_key":"%s"}}]}}
                """
                        .formatted(hashA, hashA, listingA),
                0));

        var details = provider.reply(UUID.randomUUID(), "Laptop").details();
        var product = details.products().getFirst();

        assertThat(product.aiProductId()).isEqualTo(hashA);
        assertThat(product.aiListingId()).isEqualTo(listingA);
        assertThat(product.productId()).isNull();
        var linked = details.withCatalogIds(java.util.Map.of(hashA, "55792"), java.util.Map.of(listingA, "30569"))
                .products()
                .getFirst();
        String sent = json.writeValueAsString(linked);
        assertThat(sent)
                .contains("\"productId\":\"55792\"", "\"offerId\":\"30569\"")
                .doesNotContain(hashA, listingA);
    }

    @Test
    void sendsSubjectIdWhenOpeningTheAiSession() {
        messageReplies.add(new Planned(200, ENVELOPE.formatted(1), 0));
        messageReplies.add(new Planned(200, ENVELOPE.formatted(1), 0));
        UUID user = UUID.randomUUID();

        provider.reply(user, UUID.randomUUID(), "Laptop dưới 20 triệu");
        provider.reply(UUID.randomUUID(), "Không có tài khoản");

        var opens = seen.stream().filter(s -> s.path().equals("/sessions")).toList();
        assertThat(opens).hasSize(2);
        assertThat(opens.get(0).body().get("subject_id").asText()).isEqualTo(user.toString());
        assertThat(opens.get(0).authorization()).isNull();
        assertThat(opens.get(1).body())
                .as("không có người dùng thì không gửi body")
                .isNull();
    }

    @Test
    void keepsOneAiSessionPerConversationAndFollowsTheReturnedVersion() {
        messageReplies.add(new Planned(200, ENVELOPE.formatted(1), 0));
        messageReplies.add(new Planned(200, ENVELOPE.formatted(2), 0));
        UUID conversation = UUID.randomUUID();

        var first = provider.reply(conversation, "Laptop dưới 20 triệu");
        provider.reply(conversation, "Ưu tiên máy nhẹ");

        assertThat(sessionsCreated).isEqualTo(1);
        var posts = messagePosts();
        assertThat(posts).extracting(Seen::path).containsOnly("/sessions/s1/messages");
        assertThat(posts).extracting(Seen::authorization).containsOnly("Bearer t1");
        assertThat(posts.get(0).body().get("expected_version").asLong()).isZero();
        assertThat(posts.get(1).body().get("expected_version").asLong()).isEqualTo(1);
        assertThat(posts.get(0).body().get("request_id").asText())
                .isNotEqualTo(posts.get(1).body().get("request_id").asText());
        assertThat(posts.get(1).body().get("query").asText()).isEqualTo("Ưu tiên máy nhẹ");

        assertThat(first.content()).isEqualTo("Có 1 mẫu phù hợp.");
        assertThat(first.productIds())
                .as("mã AI chưa khớp mã web nên không gắn thẻ")
                .isEmpty();
        var details = first.details();
        assertThat(details.status()).isEqualTo("recommended");
        assertThat(details.steps()).containsExactly("Đã cập nhật yêu cầu", "Đã tổng hợp câu trả lời");
        var product = details.products().getFirst();
        assertThat(product.name()).isEqualTo("Laptop A 16GB");
        assertThat(product.price()).isEqualByComparingTo(new BigDecimal("18299000"));
        assertThat(product.availability()).isEqualTo("IN_STOCK");
        assertThat(product.specs())
                .containsExactly("Core i5 1235U", "RAM 16 GB", "Lưu trữ 512 GB", "14 inch", "1,08 kg");
        assertThat(product.reason()).isEqualTo("Nhẹ, đủ RAM");
        assertThat(product.limitations()).containsExactly("Hãng ít phổ biến");
        assertThat(details.toString()).doesNotContain("không được lộ", "secret");
    }

    @Test
    void differentConversationsGetDifferentAiSessions() {
        messageReplies.add(new Planned(200, ENVELOPE.formatted(1), 0));
        messageReplies.add(new Planned(200, ENVELOPE.formatted(1), 0));
        provider.reply(UUID.randomUUID(), "a");
        provider.reply(UUID.randomUUID(), "b");
        assertThat(sessionsCreated).isEqualTo(2);
    }

    @Test
    void timeoutIsRetriedWithTheSameRequestId() {
        messageReplies.add(new Planned(200, ENVELOPE.formatted(1), 1500));
        messageReplies.add(new Planned(200, ENVELOPE.formatted(1), 0));

        var reply = provider.reply(UUID.randomUUID(), "Laptop");

        assertThat(reply.content()).isEqualTo("Có 1 mẫu phù hợp.");
        var posts = messagePosts();
        assertThat(posts).hasSize(2);
        assertThat(posts.get(1).body()).isEqualTo(posts.get(0).body());
    }

    @Test
    void expiredAiSessionIsReopenedOnce() {
        messageReplies.add(new Planned(404, "{\"detail\":\"Session not found\"}", 0));
        messageReplies.add(new Planned(200, ENVELOPE.formatted(1), 0));

        provider.reply(UUID.randomUUID(), "Laptop");

        assertThat(sessionsCreated).isEqualTo(2);
        assertThat(messagePosts())
                .extracting(Seen::path)
                .containsExactly("/sessions/s1/messages", "/sessions/s2/messages");
        assertThat(messagePosts().get(1).authorization()).isEqualTo("Bearer t2");
    }

    @Test
    void staleVersionReadsTheSessionAndResendsWithTheLatestVersion() {
        messageReplies.add(new Planned(409, "{\"detail\":\"Session version changed\"}", 0));
        sessionReads.add(new Planned(200, "{\"version\":4,\"busy\":false,\"turns\":[]}", 0));
        messageReplies.add(new Planned(200, ENVELOPE.formatted(5), 0));

        provider.reply(UUID.randomUUID(), "Laptop");

        var posts = messagePosts();
        assertThat(posts.get(1).body().get("expected_version").asLong()).isEqualTo(4);
        assertThat(seen.stream()
                        .filter(s -> s.method().equals("GET"))
                        .findFirst()
                        .orElseThrow()
                        .authorization())
                .isEqualTo("Bearer t1");
    }

    @Test
    void busySessionAsksTheUserToWait() {
        messageReplies.add(new Planned(409, "{\"detail\":\"busy\"}", 0));
        sessionReads.add(new Planned(200, "{\"version\":1,\"busy\":true,\"turns\":[]}", 0));

        assertThatThrownBy(() -> provider.reply(UUID.randomUUID(), "Laptop"))
                .isInstanceOfSatisfying(
                        ApiException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(messagePosts()).hasSize(1);
    }

    @Test
    void serverErrorsBecomeAFriendlyBadGatewayWithoutDetails() {
        messageReplies.add(new Planned(500, "{\"detail\":\"Traceback postgres://user:pass@host\"}", 0));

        assertThatThrownBy(() -> provider.reply(UUID.randomUUID(), "Laptop"))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(e.getReason()).isEqualTo(AdvisorChatProvider.UNAVAILABLE);
                });
    }

    @Test
    void sourceUnavailableShowsAFriendlyMessageInsteadOfTheRawAnswer() throws IOException {
        var reply = provider.toReply(json.readTree(
                "{\"status\":\"source_unavailable\",\"answer\":\"psycopg.OperationalError ...\",\"progress\":[]}"));
        assertThat(reply.content()).isEqualTo(AdvisorChatProvider.UNAVAILABLE);
        assertThat(reply.details().products()).isEmpty();
    }

    @Test
    void productCardsAreUsedWhenThereIsNoTable() throws IOException {
        var reply = provider.toReply(
                json.readTree(
                        """
                {"status":"recommended","answer":"ok","product_table":[],
                 "product_cards":[{"product_id":"p","name":"Điện thoại B","brand":"B",
                   "offer":{"price_vnd":4090000,"availability_status":"IN_STOCK"},
                   "attributes":{"cpu_details":"Octa-core","display_size_inch":6.79}}]}
                """));
        var product = reply.details().products().getFirst();
        assertThat(product.name()).isEqualTo("Điện thoại B");
        assertThat(product.price()).isEqualByComparingTo(new BigDecimal("4090000"));
        assertThat(product.specs()).containsExactly("6,79 inch");
        assertThat(product.reason()).isNull();
    }
}
