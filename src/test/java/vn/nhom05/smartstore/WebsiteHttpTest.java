package vn.nhom05.smartstore;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import vn.nhom05.smartstore.product.service.CatalogService;

/** Kiểm tra server HTTP thật, cookie, CSRF, template và API cùng nhau; không thay thế kiểm tra thị giác. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class WebsiteHttpTest {
    @LocalServerPort
    int port;

    @Autowired
    ObjectMapper json;

    @Autowired
    CatalogService catalog;

    private class Session {
        final HttpClient client = HttpClient.newBuilder()
                .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        String token;
        String header;

        HttpResponse<String> request(String method, String path, String body, String contentType) throws Exception {
            var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                    .timeout(Duration.ofSeconds(20));
            if (body != null) builder.header("Content-Type", contentType);
            if (!method.equals("GET") && token != null) builder.header(header, token);
            return client.send(
                    builder.method(
                                    method,
                                    body == null
                                            ? HttpRequest.BodyPublishers.noBody()
                                            : HttpRequest.BodyPublishers.ofString(body))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
        }

        JsonNode api(String method, String path, Object body, int status) throws Exception {
            var response = request(
                    method, "/api/v1" + path, body == null ? null : json.writeValueAsString(body), "application/json");
            assertThat(response.statusCode())
                    .as(method + " " + path + " " + response.body())
                    .isEqualTo(status);
            return response.body().isBlank() ? json.nullNode() : json.readTree(response.body());
        }

        void csrf() throws Exception {
            var response = api("GET", "/auth/csrf", null, 200);
            token = response.get("token").asText();
            header = response.get("headerName").asText();
        }

        void login(String email, String password) throws Exception {
            csrf();
            var response = request(
                    "POST",
                    "/api/v1/auth/login",
                    "email=" + email + "&password=" + password,
                    "application/x-www-form-urlencoded");
            assertThat(response.statusCode()).isEqualTo(200);
            csrf();
        }

        void page(String path) throws Exception {
            var response = request("GET", path, null, null);
            assertThat(response.statusCode()).as(path).isEqualTo(200);
            assertThat(Jsoup.parse(response.body()).select("#main-content")).hasSize(1);
            assertThat(response.body()).doesNotContain("th:replace", "Whitelabel Error Page");
        }
    }

    @Test
    void publicPagesRenderAndAllLocalResourcesAndLinksResolve() throws Exception {
        var session = new Session();
        Set<String> pages = new LinkedHashSet<>(List.of(
                "/",
                "/products",
                "/categories",
                "/suppliers",
                "/suppliers/compare",
                "/compare",
                "/recommendations",
                "/login",
                "/register",
                "/verify",
                "/forgot-password"));
        catalog.featured(100).forEach(p -> pages.add("/products/" + p.id()));
        catalog.categories().forEach(c -> pages.add("/products?category=" + c.id()));
        catalog.suppliers().forEach(s -> pages.add("/suppliers/" + s.id()));
        Set<String> links = new LinkedHashSet<>();
        for (String path : pages) {
            var response = session.request("GET", path, null, null);
            assertThat(response.statusCode()).as(path).isEqualTo(200);
            var document = Jsoup.parse(response.body());
            assertThat(document.select("#main-content")).as(path).hasSize(1);
            for (var element : document.select("[href], script[src], img[src], use[href]")) {
                String target = element.hasAttr("href") ? element.attr("href") : element.attr("src");
                if (target.startsWith("/") && !target.startsWith("//")) links.add(target.split("#", 2)[0]);
            }
        }
        for (String link : links) {
            var response = session.request("GET", link, null, null);
            assertThat(response.statusCode()).as(link).isIn(200, 302);
            if (response.statusCode() == 302)
                assertThat(response.headers().firstValue("Location").orElseThrow())
                        .isNotBlank();
        }
        System.out.println("HTTP website: " + pages.size() + " rendered pages, " + links.size()
                + " local links/resources checked");
    }

    @Test
    void customerJourneyWorksWithRealSessionCookiesAndCsrf() throws Exception {
        var session = new Session();
        session.api("GET", "/me", null, 401);
        session.api("POST", "/auth/register", Map.of(), 403);
        session.csrf();
        String email = UUID.randomUUID() + "@example.test";
        String phone = String.format("09%08d", ThreadLocalRandom.current().nextInt(100_000_000));
        session.api(
                "POST",
                "/auth/register",
                Map.of("email", email, "phone", phone, "password", "StrongPass123!", "fullName", "HTTP QA"),
                201);
        session.api("GET", "/me", null, 401);
        var code = session.api("POST", "/auth/verification/send", Map.of("channel", "EMAIL"), 200);
        var verified = session.api(
                "POST",
                "/auth/verification/confirm",
                Map.of("channel", "EMAIL", "code", code.get("revealedCode").asText()),
                200);
        assertThat(verified.get("authenticated").asBoolean()).isTrue();
        session.csrf();
        var options = session.api("GET", "/me/explicit-profile/options", null, 200);
        session.api(
                "PUT",
                "/me/explicit-profile",
                Map.of(
                        "domains",
                        List.of(options.get("domains").get(0).get("code").asText()),
                        "preferred_brands",
                        List.of(),
                        "preferred_categories",
                        List.of(),
                        "budget_band",
                        "flexible"),
                200);
        assertThat(session.api("GET", "/me", null, 200)
                        .get("explicitProfileCompleted")
                        .asBoolean())
                .isTrue();

        var card = session.api("GET", "/products?inStock=true&size=1", null, 200)
                .get("items")
                .get(0);
        String product = card.get("id").asText();
        String offer = card.get("bestOffer").get("id").asText();
        session.api("PUT", "/favorites/" + product, null, 200);
        session.api("PUT", "/cart/items/" + offer, Map.of("quantity", 2), 200);
        var cart = session.api("GET", "/cart", null, 200);
        assertThat(new BigDecimal(cart.get("total").asText()))
                .isEqualByComparingTo(
                        new BigDecimal(card.get("bestOffer").get("price").asText()).multiply(BigDecimal.TWO));
        session.api("PUT", "/cart/items/" + offer, Map.of("quantity", 100), 400);
        var recommendation =
                session.api("POST", "/recommendations", Map.of("maxBudget", "50000000", "preferences", Map.of()), 200);
        assertThat(recommendation.get("status").asText()).isEqualTo("FALLBACK");
        session.api("GET", "/recommendations/" + recommendation.get("requestId").asText(), null, 200);
        String conversation = session.api("POST", "/conversations", Map.of("title", "HTTP QA"), 200)
                .get("id")
                .asText();
        var messages = session.api(
                "POST", "/conversations/" + conversation + "/messages", Map.of("content", "Tìm laptop"), 200);
        assertThat(messages.size()).isEqualTo(2);
        assertThat(messages.get(0).get("sender").asText()).isEqualTo("USER");
        assertThat(messages.get(1).get("sender").asText()).isEqualTo("ASSISTANT");
        var event = Map.of(
                "id",
                UUID.randomUUID().toString(),
                "type",
                "product_view",
                "occurredAt",
                Instant.now().toString(),
                "path",
                "/products/" + product,
                "productId",
                product,
                "payload",
                Map.of());
        session.api("POST", "/events", Map.of("events", List.of(event)), 200);
        session.api("POST", "/events", Map.of("events", List.of(event)), 200);
        assertThat(session.api("GET", "/me/events", null, 200).size()).isEqualTo(1);
        for (String path : List.of(
                "/cart",
                "/favorites",
                "/favorites?sort=price-asc",
                "/profile",
                "/profile/preferences",
                "/profile/email",
                "/profile/phone",
                "/profile/password",
                "/profile/verify")) session.page(path);
        session.api("GET", "/admin/dashboard", null, 403);
        session.api("POST", "/auth/logout", null, 204);
        session.api("GET", "/cart", null, 401);
        session.login(email, "StrongPass123!");
        assertThat(session.api("GET", "/favorites", null, 200).size()).isEqualTo(1);
        assertThat(session.api("GET", "/cart", null, 200).get("quantity").asInt())
                .isEqualTo(2);
        session.api("DELETE", "/favorites/" + product, null, 200);
        session.api("DELETE", "/cart/items/" + offer, null, 200);
        assertThat(session.api("GET", "/cart", null, 200).get("total").asText()).isEqualTo("0.00");
    }

    @Test
    void passwordResetDoesNotExposeAccountExistenceThroughStatusOrResponseFields() throws Exception {
        var session = new Session();
        session.csrf();
        var unknown = session.api(
                "POST", "/auth/password-reset/request", Map.of("identifier", UUID.randomUUID() + "@example.test"), 200);
        var known =
                session.api("POST", "/auth/password-reset/request", Map.of("identifier", "customer@example.test"), 200);
        // Test bật mã thử; ở production không có trường này.
        ((com.fasterxml.jackson.databind.node.ObjectNode) known).remove("revealedCode");
        assertThat(known).isEqualTo(unknown);
        assertThat(session.api(
                        "POST", "/auth/password-reset/request", Map.of("identifier", "customer@example.test"), 200))
                .isEqualTo(unknown);
    }

    @Test
    void adminPagesAndRoleBoundariesWorkOverHttp() throws Exception {
        var session = new Session();
        session.login("admin@example.test", "DemoAdmin123!");
        session.page("/admin");
        session.page("/profile");
        for (String route : List.of("/admin/dashboard", "/admin/users", "/admin/catalog-status"))
            session.api("GET", route, null, 200);
        for (String route : List.of("/cart", "/favorites", "/conversations", "/me/explicit-profile"))
            session.api("GET", route, null, 403);
        session.api("POST", "/recommendations", Map.of(), 403);
    }
}
