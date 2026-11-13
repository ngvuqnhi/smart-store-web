package vn.nhom05.smartstore;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Giữ đúng mô hình MVC theo lớp: controller → service → repository.
 * Controller nhận request và trả kết quả; service chứa nghiệp vụ; chỉ repository viết SQL.
 */
class ArchitectureTest {
    private static final Path ROOT = Path.of("src/main/java/vn/nhom05/smartstore");
    private static final Set<String> LAYERS = Set.of("controller", "service", "repository", "dto", "provider");
    private static final Set<String> SHARED = Set.of("common", "config");

    private static List<Path> sources() throws IOException {
        try (Stream<Path> files = Files.walk(ROOT)) {
            return files.filter(f -> f.toString().endsWith(".java")).toList();
        }
    }

    private static String layer(Path file) {
        return file.getParent().getFileName().toString();
    }

    @Test
    void onlyRepositoriesWriteSql() throws IOException {
        var offenders = sources().stream()
                .filter(f -> read(f).contains("JdbcTemplate") && !layer(f).equals("repository"))
                .toList();
        assertThat(offenders).as("JdbcTemplate chỉ được dùng trong repository").isEmpty();
    }

    @Test
    void controllersOnlyCallServices() throws IOException {
        var offenders = sources().stream()
                .filter(f -> layer(f).equals("controller"))
                .filter(f -> read(f).contains(".repository."))
                .toList();
        assertThat(offenders)
                .as("Controller gọi service, không gọi thẳng repository")
                .isEmpty();
    }

    @Test
    void servicesDoNotDependOnHttpRequests() throws IOException {
        var offenders = sources().stream()
                .filter(f -> !layer(f).equals("controller"))
                .filter(f -> read(f).contains("import jakarta.servlet") || read(f).contains(".controller."))
                .filter(f -> !SHARED.contains(layer(f)))
                .toList();
        assertThat(offenders)
                .as("Service/repository không đọc HttpSession hay request; controller truyền giá trị cần thiết")
                .isEmpty();
    }

    @Test
    void everyFeatureClassSitsInALayer() throws IOException {
        var offenders = sources().stream()
                .filter(f -> !f.getParent().equals(ROOT))
                .filter(f -> !SHARED.contains(layer(f)) && !LAYERS.contains(layer(f)))
                .toList();
        assertThat(offenders)
                .as("Mỗi chức năng chia thành controller/service/repository/dto (provider cho nguồn AI)")
                .isEmpty();
    }

    @Test
    void importsAreExplicit() throws IOException {
        var offenders = sources().stream()
                .filter(f -> read(f).lines().anyMatch(line -> line.startsWith("import ") && line.endsWith(".*;")))
                .toList();
        assertThat(offenders).as("Import từng lớp, không dùng import *").isEmpty();
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
