package vn.nhom05.smartstore;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.favorite.service.FavoriteService;
import vn.nhom05.smartstore.product.service.CatalogService;
import vn.nhom05.smartstore.user.service.VerificationService;
import vn.nhom05.smartstore.user.service.VerificationService.Purpose;

@SpringBootTest
@ActiveProfiles("test")
class BusinessRulesIntegrationTest {
    @Autowired
    JdbcTemplate db;

    @Autowired
    FavoriteService favorites;

    @Autowired
    CatalogService catalog;

    @Autowired
    VerificationService verification;

    private UUID customer() {
        UUID id = UUID.randomUUID();
        db.update("INSERT INTO app.users(id,email,password_hash) VALUES (?,?,?)", id, id + "@example.test", "unused");
        return id;
    }

    private List<Integer> concurrently(List<Callable<Integer>> actions) throws Exception {
        CountDownLatch ready = new CountDownLatch(actions.size());
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(actions.size())) {
            var futures = actions.stream()
                    .map(action -> executor.submit(() -> {
                        ready.countDown();
                        if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Start timeout");
                        try {
                            return action.call();
                        } catch (ApiException ex) {
                            return ex.getStatusCode().value();
                        }
                    }))
                    .toList();
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<Integer> results = new ArrayList<>();
            for (var future : futures) results.add(future.get(20, TimeUnit.SECONDS));
            return results;
        }
    }

    @Test
    void favoritesUseOneCanonicalProductId() {
        UUID user = customer();
        String id = catalog.featured(1).getFirst().id();
        favorites.add(user, id);
        favorites.add(user, "0" + id);
        assertThat(favorites.ids(user)).containsExactly(id);
        assertThat(favorites.list(user).getFirst().product()).isNotNull();
        favorites.remove(user, "0" + id);
        assertThat(favorites.ids(user)).isEmpty();
        assertThat(catalog.compare(List.of(id, "0" + id)).products()).hasSize(1);
    }

    @Test
    void concurrentFavoriteAddsRespectTheLimit() throws Exception {
        UUID user = customer();
        db.update(
                "INSERT INTO app.favorites(user_id,product_key) SELECT ?, 'removed-' || n FROM generate_series(1,499) n",
                user);
        var actions = catalog.featured(8).stream()
                .<Callable<Integer>>map(product -> () -> {
                    favorites.add(user, product.id());
                    return 200;
                })
                .toList();
        assertThat(actions).hasSize(8);
        assertThat(concurrently(actions))
                .containsOnly(200, 409)
                .filteredOn(code -> code == 200)
                .hasSize(1);
        assertThat(favorites.ids(user)).hasSize(500);
    }

    @Test
    void verificationCodeCanOnlyBeConsumedOnceUnderConcurrency() throws Exception {
        UUID user = customer();
        var sent = verification.send(user, Purpose.VERIFY_EMAIL, "EMAIL", user + "@example.test");
        List<Callable<Integer>> actions = new ArrayList<>();
        for (int i = 0; i < 8; i++)
            actions.add(() -> {
                verification.confirm(user, Purpose.VERIFY_EMAIL, sent.revealedCode());
                return 200;
            });
        assertThat(concurrently(actions))
                .containsOnly(200, 400)
                .filteredOn(code -> code == 200)
                .hasSize(1);
    }

    @Test
    void concurrentIncorrectCodesCannotExceedFiveAttempts() throws Exception {
        UUID user = customer();
        var sent = verification.send(user, Purpose.VERIFY_EMAIL, "EMAIL", user + "@example.test");
        String wrong = sent.revealedCode().equals("000000") ? "000001" : "000000";
        List<Callable<Integer>> actions = new ArrayList<>();
        for (int i = 0; i < 8; i++)
            actions.add(() -> {
                verification.confirm(user, Purpose.VERIFY_EMAIL, wrong);
                return 200;
            });
        assertThat(concurrently(actions)).containsOnly(400);
        assertThat(db.queryForObject(
                        "SELECT attempts FROM app.verification_codes WHERE user_id=?", Integer.class, user))
                .isEqualTo(5);
    }

    @Test
    void concurrentSendsRespectTheResendInterval() throws Exception {
        UUID user = customer();
        List<Callable<Integer>> actions = new ArrayList<>();
        for (int i = 0; i < 8; i++)
            actions.add(() -> {
                verification.send(user, Purpose.VERIFY_EMAIL, "EMAIL", user + "@example.test");
                return 200;
            });
        assertThat(concurrently(actions))
                .containsOnly(200, 429)
                .filteredOn(code -> code == 200)
                .hasSize(1);
        assertThat(db.queryForObject(
                        "SELECT count(*) FROM app.verification_codes WHERE user_id=?", Integer.class, user))
                .isEqualTo(1);
    }
}
