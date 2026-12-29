package vn.nhom05.smartstore.chatbot.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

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
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import vn.nhom05.smartstore.common.ApiException;

class AdvisorChatProviderTest {
    record Seen(String method, String path, String authorization, JsonNode body) {}

    record Planned(int status, String body, long delayMs, String retryAfter) {
        Planned(int status, String body, long delayMs) {
            this(status, body, delayMs, null);
        }
    }

    private final ObjectMapper json = new ObjectMapper();
    private final List<Seen> seen = Collections.synchronizedList(new ArrayList<>());
    private final Deque<Planned> messageReplies = new ConcurrentLinkedDeque<>();
    private final Deque<Planned> sessionReads = new ConcurrentLinkedDeque<>();
    private final Map<UUID, AiSessionStore.AiSession> stored = new ConcurrentHashMap<>();
    private final AiSessionStore store = new AiSessionStore() {
        @Override
        public Optional<AiSession> aiSession(UUID conversationId) {
            return Optional.ofNullable(stored.get(conversationId));
        }

        @Override
        public void saveAiSession(UUID conversationId, AiSession session) {
            stored.put(conversationId, session);
        }
    };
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
        provider = newProvider(store);
    }

    private AdvisorChatProvider newProvider(AiSessionStore sessions) {
        return new AdvisorChatProvider(
                "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofMillis(800), json, sessions);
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
        } else if (method.equals("GET") && path.equals("/health")) {
            reply = new Planned(200, "{\"status\":\"ok\"}", 0);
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
        if (reply.retryAfter() != null) exchange.getResponseHeaders().add("Retry-After", reply.retryAfter());
        exchange.sendResponseHeaders(reply.status(), body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private List<Seen> messagePosts() {
        return seen.stream().filter(s -> s.path().endsWith("/messages")).toList();
    }

    private List<String> requestIds() {
        return messagePosts().stream()
                .map(s -> s.body().get("request_id").asText())
                .toList();
    }

    private static void assertFailsWith(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatusCode())
                .isEqualTo(status));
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
        assertThat(product.productId()).isNull();
        var linked = details.withCatalogIds(java.util.Map.of(hashA, "55792"))
                .products()
                .getFirst();
        String sent = json.writeValueAsString(linked);
        assertThat(sent)
                .contains("\"productId\":\"55792\"")
                .doesNotContain("offerId")
                .doesNotContain(hashA, listingA);
    }

    @Test
    void opensTheAiSessionWithoutAnyUserIdentity() {
        messageReplies.add(new Planned(200, ENVELOPE.formatted(1), 0));

        provider.reply(UUID.randomUUID(), "Laptop dưới 20 triệu");

        var opens = seen.stream().filter(s -> s.path().equals("/sessions")).toList();
        assertThat(opens).hasSize(1);
        assertThat(opens.get(0).authorization()).isNull();
        assertThat(opens.get(0).body())
                .as("không gửi subject_id hay hồ sơ sở thích")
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
    void savedAiSessionContinuesTheConversationAfterTheServerRestarts() {
        messageReplies.add(new Planned(200, ENVELOPE.formatted(1), 0));
        messageReplies.add(new Planned(200, ENVELOPE.formatted(2), 0));
        UUID conversation = UUID.randomUUID();

        provider.reply(conversation, "Laptop dưới 20 triệu");
        assertThat(stored).containsEntry(conversation, new AiSessionStore.AiSession("s1", "t1", 1));
        newProvider(store).reply(conversation, "Ưu tiên máy nhẹ");

        assertThat(sessionsCreated).as("không mở phiên AI mới").isEqualTo(1);
        var resumed = messagePosts().get(1);
        assertThat(resumed.path()).isEqualTo("/sessions/s1/messages");
        assertThat(resumed.authorization()).isEqualTo("Bearer t1");
        assertThat(resumed.body().get("expected_version").asLong()).isEqualTo(1);
        assertThat(stored).containsEntry(conversation, new AiSessionStore.AiSession("s1", "t1", 2));
    }

    @Test
    void aSessionThatCannotBeSavedStillAnswers() {
        messageReplies.add(new Planned(200, ENVELOPE.formatted(1), 0));
        AiSessionStore broken = new AiSessionStore() {
            @Override
            public Optional<AiSession> aiSession(UUID conversationId) {
                return Optional.empty();
            }

            @Override
            public void saveAiSession(UUID conversationId, AiSession session) {
                throw new IllegalStateException("database down");
            }
        };

        var reply = newProvider(broken).reply(UUID.randomUUID(), "Laptop");

        assertThat(reply.content()).isEqualTo("Có 1 mẫu phù hợp.");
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
    void expiredAiSessionIsReopenedOnceWithTheSameRequestId() {
        messageReplies.add(new Planned(404, "{\"detail\":\"Session not found\"}", 0));
        messageReplies.add(new Planned(200, ENVELOPE.formatted(1), 0));

        UUID conversation = UUID.randomUUID();
        provider.reply(conversation, "Laptop");

        assertThat(sessionsCreated).isEqualTo(2);
        assertThat(stored).containsEntry(conversation, new AiSessionStore.AiSession("s2", "t2", 1));
        assertThat(messagePosts())
                .extracting(Seen::path)
                .containsExactly("/sessions/s1/messages", "/sessions/s2/messages");
        assertThat(messagePosts().get(1).authorization()).isEqualTo("Bearer t2");
        assertThat(requestIds()).hasSize(2).containsOnly(requestIds().getFirst());
    }

    @Test
    void staleVersionReadsTheSessionAndResendsTheSameRequestWithTheLatestVersion() {
        messageReplies.add(
                new Planned(409, "{\"detail\":\"Session version changed\",\"code\":\"version_conflict\"}", 0));
        sessionReads.add(new Planned(200, "{\"version\":4,\"busy\":false,\"turns\":[]}", 0));
        messageReplies.add(new Planned(200, ENVELOPE.formatted(5), 0));

        provider.reply(UUID.randomUUID(), "Laptop");

        var posts = messagePosts();
        assertThat(posts.get(1).body().get("expected_version").asLong()).isEqualTo(4);
        assertThat(requestIds()).hasSize(2).containsOnly(requestIds().getFirst());
        assertThat(seen.stream()
                        .filter(s -> s.method().equals("GET"))
                        .findFirst()
                        .orElseThrow()
                        .authorization())
                .isEqualTo("Bearer t1");
    }

    @Test
    void busySessionWaitsForTheRunningTurnThenSendsTheSameRequest() {
        messageReplies.add(new Planned(409, "{\"detail\":\"busy\",\"code\":\"session_busy\"}", 0, "0"));
        sessionReads.add(new Planned(200, "{\"version\":1,\"busy\":true,\"turns\":[]}", 0));
        messageReplies.add(new Planned(200, ENVELOPE.formatted(2), 0));

        var reply = provider.reply(UUID.randomUUID(), "Laptop");

        assertThat(reply.content()).isEqualTo("Có 1 mẫu phù hợp.");
        assertThat(messagePosts().get(1).body().get("expected_version").asLong())
                .isEqualTo(1);
        assertThat(requestIds()).hasSize(2).containsOnly(requestIds().getFirst());
    }

    @Test
    void busySessionThatOutlastsTheTurnAsksTheUserToWait() {
        // Retry-After 5s vượt hạn của lượt trong test (2 × 800ms): không chờ, báo bận ngay.
        messageReplies.add(new Planned(409, "{\"detail\":\"busy\",\"code\":\"session_busy\"}", 0, "5"));
        sessionReads.add(new Planned(200, "{\"version\":1,\"busy\":true,\"turns\":[]}", 0));
        UUID conversation = UUID.randomUUID();

        assertFailsWith(() -> provider.reply(conversation, "Laptop"), HttpStatus.CONFLICT);
        assertThat(messagePosts()).hasSize(1);
        assertThat(stored)
                .as("lượt lỗi vẫn lưu phiên và version đã đọc lại")
                .containsEntry(conversation, new AiSessionStore.AiSession("s1", "t1", 1));
    }

    @Test
    void reusedRequestIdIsNeverRetried() {
        messageReplies.add(new Planned(409, "{\"detail\":\"reused\",\"code\":\"request_id_reused\"}", 0));

        assertFailsWith(() -> provider.reply(UUID.randomUUID(), "Laptop"), HttpStatus.BAD_GATEWAY);
        assertThat(messagePosts()).hasSize(1);
        assertThat(seen).noneMatch(s -> s.method().equals("GET"));
    }

    @Test
    void stillProcessingIsRetriedAfterRetryAfterWithTheSameRequest() {
        messageReplies.add(new Planned(503, "{\"detail\":\"Request still processing\"}", 0, "0"));
        messageReplies.add(new Planned(503, "{\"detail\":\"Request still processing\"}", 0, "0"));
        messageReplies.add(new Planned(200, ENVELOPE.formatted(1), 0));

        var reply = provider.reply(UUID.randomUUID(), "Laptop");

        assertThat(reply.content()).isEqualTo("Có 1 mẫu phù hợp.");
        var posts = messagePosts();
        assertThat(posts).hasSize(3);
        assertThat(posts.get(1).body()).isEqualTo(posts.get(0).body());
        assertThat(posts.get(2).body()).isEqualTo(posts.get(0).body());
    }

    @Test
    void unavailableBeyondTheTurnDeadlineFailsWithoutWaiting() {
        messageReplies.add(new Planned(503, "{\"detail\":\"retry later\"}", 0, "5"));

        assertFailsWith(() -> provider.reply(UUID.randomUUID(), "Laptop"), HttpStatus.BAD_GATEWAY);
        assertThat(messagePosts()).hasSize(1);
    }

    @Test
    void invalidRequestIsNotRetried() {
        messageReplies.add(new Planned(422, "{\"detail\":[]}", 0));

        assertFailsWith(() -> provider.reply(UUID.randomUUID(), "Laptop"), HttpStatus.BAD_GATEWAY);
        assertThat(messagePosts()).hasSize(1);
    }

    @Test
    void failedAiTurnStillShowsTheFriendlyAnswer() {
        messageReplies.add(new Planned(
                502,
                "{\"request_id\":\"x\",\"version\":3,\"response\":{\"status\":\"source_unavailable\",\"answer\":\"x\","
                        + "\"metadata\":{\"error_code\":\"model_unavailable\"}}}",
                0));
        UUID conversation = UUID.randomUUID();

        var reply = provider.reply(conversation, "Laptop");
        messageReplies.add(new Planned(200, ENVELOPE.formatted(4), 0));
        provider.reply(conversation, "Laptop nhẹ");

        assertThat(reply.content()).isEqualTo(vn.nhom05.smartstore.chatbot.dto.ChatMessage.UNAVAILABLE);
        assertThat(messagePosts().get(1).body().get("expected_version").asLong())
                .isEqualTo(3);
        assertThat(requestIds().get(1)).isNotEqualTo(requestIds().get(0));
    }

    @Test
    void warmUpCallsHealthAtMostOnceAMinuteWithoutOpeningASession() throws InterruptedException {
        provider.warmUp();
        provider.warmUp();

        long until = System.nanoTime() + Duration.ofSeconds(2).toNanos();
        while (seen.isEmpty() && System.nanoTime() < until) Thread.sleep(20);
        Thread.sleep(100);
        assertThat(seen).extracting(Seen::method, Seen::path).containsExactly(tuple("GET", "/health"));
        assertThat(sessionsCreated).isZero();
    }

    @Test
    void serverErrorsBecomeAFriendlyBadGatewayWithoutDetails() {
        messageReplies.add(new Planned(500, "{\"detail\":\"Traceback postgres://user:pass@host\"}", 0));

        assertThatThrownBy(() -> provider.reply(UUID.randomUUID(), "Laptop"))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(e.getReason()).isEqualTo(vn.nhom05.smartstore.chatbot.dto.ChatMessage.UNAVAILABLE);
                });
    }

    @Test
    void sourceUnavailableShowsAFriendlyMessageInsteadOfTheRawAnswer() throws IOException {
        var reply = provider.toReply(json.readTree(
                "{\"status\":\"source_unavailable\",\"answer\":\"psycopg.OperationalError ...\",\"progress\":[]}"));
        assertThat(reply.content()).isEqualTo(vn.nhom05.smartstore.chatbot.dto.ChatMessage.UNAVAILABLE);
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
