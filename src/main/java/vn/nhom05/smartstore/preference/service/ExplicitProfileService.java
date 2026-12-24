package vn.nhom05.smartstore.preference.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import vn.nhom05.smartstore.common.ApiException;
import vn.nhom05.smartstore.preference.dto.ExplicitProfileOptions;
import vn.nhom05.smartstore.preference.dto.ExplicitProfileOptions.Limits;
import vn.nhom05.smartstore.preference.dto.ExplicitProfileOptions.Option;
import vn.nhom05.smartstore.preference.dto.ExplicitProfileRequest;
import vn.nhom05.smartstore.preference.dto.ExplicitProfileView;
import vn.nhom05.smartstore.preference.dto.ExplicitProfileView.Choice;
import vn.nhom05.smartstore.preference.repository.ExplicitProfileRepository;
import vn.nhom05.smartstore.preference.repository.ExplicitProfileRepository.Row;
import vn.nhom05.smartstore.product.dto.Brand;
import vn.nhom05.smartstore.product.dto.Category;
import vn.nhom05.smartstore.product.service.CatalogService;

/**
 * Hồ sơ sở thích do người dùng tự chọn, lưu trong schema app. Hiện chưa gửi cho AI: cá nhân hóa là hướng mở rộng sau
 * này và khi đó hồ sơ chỉ là ngữ cảnh mềm, không dùng làm bộ lọc.
 */
@Service
public class ExplicitProfileService {
    static final int MIN_DOMAINS = 1;
    static final int MAX_DOMAINS = 2;
    static final int MAX_BRANDS = 3;
    static final int MAX_CATEGORIES = 4;
    private static final int CATEGORY_OPTIONS = 16;

    private static final int BRAND_OPTIONS = 24;

    private final ExplicitProfileRepository profiles;
    private final CatalogService catalog;

    public ExplicitProfileService(ExplicitProfileRepository profiles, CatalogService catalog) {
        this.profiles = profiles;
        this.catalog = catalog;
    }

    public ExplicitProfileOptions options() {
        List<Option> categories = catalog.categories().stream()
                .filter(c -> c.code() != null)
                .limit(CATEGORY_OPTIONS)
                .map(c -> new Option(c.code(), c.name(), null, c.productCount(), c.icon()))
                .toList();
        List<Option> brands = new ArrayList<>(catalog.brands().stream()
                .limit(BRAND_OPTIONS)
                .map(b -> new Option(b.code(), b.name(), null, b.productCount(), null))
                .toList());
        brands.add(ExplicitProfileRegistry.OTHER_BRAND);
        return new ExplicitProfileOptions(
                List.copyOf(ExplicitProfileRegistry.DOMAINS.values()),
                categories,
                brands,
                List.copyOf(ExplicitProfileRegistry.BUDGETS.values()),
                new Limits(MIN_DOMAINS, MAX_DOMAINS, MAX_BRANDS, MAX_CATEGORIES));
    }

    public boolean completed(UUID userId) {
        return profiles.exists(userId);
    }

    public ExplicitProfileView view(UUID userId) {
        return profiles.find(userId).map(this::view).orElseGet(ExplicitProfileView::empty);
    }

    public ExplicitProfileView save(UUID userId, ExplicitProfileRequest request) {
        List<String> domains = codes(request.domains());
        if (domains.size() < MIN_DOMAINS || domains.size() > MAX_DOMAINS)
            throw ApiException.invalid("Chọn 1–2 lĩnh vực.");
        for (String domain : domains)
            if (!ExplicitProfileRegistry.DOMAINS.containsKey(domain))
                throw ApiException.invalid("Lĩnh vực không hợp lệ: " + domain + ".");

        List<String> brands = codes(request.preferredBrands());
        if (brands.size() > MAX_BRANDS) throw ApiException.invalid("Chọn tối đa " + MAX_BRANDS + " thương hiệu.");
        Set<String> knownBrands = catalog.brands().stream().map(Brand::code).collect(Collectors.toSet());
        for (String brand : brands)
            if (!brand.equals(ExplicitProfileRegistry.OTHER_BRAND.code()) && !knownBrands.contains(brand))
                throw ApiException.invalid("Thương hiệu không có trong catalog: " + brand + ".");

        List<String> requested = codes(request.preferredCategories());
        if (requested.size() > MAX_CATEGORIES)
            throw ApiException.invalid("Chọn tối đa " + MAX_CATEGORIES + " danh mục.");
        List<String> categories = new ArrayList<>();
        for (String code : requested) {
            Category category = catalog.categoryByCode(code)
                    .orElseThrow(() -> ApiException.invalid("Danh mục không có trong catalog: " + code + "."));
            if (categories.contains(category.code())) throw ApiException.invalid("Mỗi danh mục chỉ chọn một lần.");
            categories.add(category.code());
        }

        String budget = request.budgetBand();
        if (budget != null && !ExplicitProfileRegistry.BUDGETS.containsKey(budget))
            throw ApiException.invalid("Khoảng ngân sách không hợp lệ.");
        profiles.save(userId, domains, brands, categories, budget);
        return view(userId);
    }

    private ExplicitProfileView view(Row row) {
        List<Choice> domains = new ArrayList<>();
        for (int i = 0; i < row.domains().size(); i++) {
            String code = row.domains().get(i);
            Option domain = ExplicitProfileRegistry.DOMAINS.get(code);
            domains.add(new Choice(code, domain == null ? code : domain.label(), i + 1));
        }
        Map<String, String> brandNames =
                catalog.brands().stream().collect(Collectors.toMap(Brand::code, Brand::name, (a, b) -> a));
        brandNames.put(ExplicitProfileRegistry.OTHER_BRAND.code(), ExplicitProfileRegistry.OTHER_BRAND.label());
        List<Choice> brands = row.brands().stream()
                .map(code -> new Choice(code, brandNames.getOrDefault(code, code), null))
                .toList();
        return new ExplicitProfileView(
                row.version(),
                true,
                domains,
                brands,
                currentCategories(row.categories()),
                row.budgetBand() == null ? null : ExplicitProfileRegistry.BUDGETS.get(row.budgetBand()),
                row.updatedAt());
    }

    private List<Choice> currentCategories(List<String> codes) {
        Map<String, Choice> choices = new LinkedHashMap<>();
        for (String code : codes) {
            Choice choice = catalog.categoryByCode(code)
                    .map(c -> new Choice(c.code(), c.name(), null))
                    .orElseGet(() -> new Choice(code, code, null));
            choices.putIfAbsent(choice.code(), choice);
        }
        return List.copyOf(choices.values());
    }

    private static List<String> codes(List<String> values) {
        if (values == null) return List.of();
        if (values.stream().anyMatch(v -> v == null || v.isBlank()))
            throw ApiException.invalid("Lựa chọn không được để trống.");
        if (new HashSet<>(values).size() != values.size()) throw ApiException.invalid("Mỗi lựa chọn chỉ chọn một lần.");
        return List.copyOf(new LinkedHashSet<>(values));
    }
}
