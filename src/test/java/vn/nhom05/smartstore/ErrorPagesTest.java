package vn.nhom05.smartstore;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

/** Trang lỗi qua server thật (MockMvc không chuyển tiếp tới /error nên không thấy được nội dung trang lỗi). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ErrorPagesTest {
    @LocalServerPort
    int port;

    @ParameterizedTest
    @CsvSource({
        "/products?page=abc, 400, Yêu cầu không hợp lệ",
        "/products?sort=xyz, 400, Yêu cầu không hợp lệ",
        "/suppliers/compare?page=-1, 400, Yêu cầu không hợp lệ",
        "/no-such-page, 404, Trang này chưa có trong cửa hàng",
        "/products/999999, 404, Trang này chưa có trong cửa hàng"
    })
    void wrongAddressesShowAReadableErrorPage(String path, int status, String text) throws Exception {
        var response = HttpClient.newHttpClient()
                .send(
                        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                                .header("Accept", "text/html")
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.body()).contains(text).contains("id=\"main-content\"");
    }
}
