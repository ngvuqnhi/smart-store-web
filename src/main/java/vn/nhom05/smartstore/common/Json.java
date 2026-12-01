package vn.nhom05.smartstore.common;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class Json {
    private final ObjectMapper mapper;

    public Json(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public String write(Object object) {
        try {
            return mapper.writeValueAsString(object);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid JSON", e);
        }
    }

    /** Mảng chuỗi JSON đã lưu (ví dụ ["education","gaming"]); null là mảng rỗng. */
    public List<String> strings(String text) {
        if (text == null) return List.of();
        try {
            return List.copyOf(mapper.readValue(text, new TypeReference<List<String>>() {}));
        } catch (Exception e) {
            throw new IllegalStateException("Invalid stored JSON", e);
        }
    }

    public Map<String, Object> object(String text) {
        try {
            return mapper.readValue(text, new TypeReference<>() {});
        } catch (Exception e) {
            throw new IllegalStateException("Invalid stored JSON", e);
        }
    }
}
