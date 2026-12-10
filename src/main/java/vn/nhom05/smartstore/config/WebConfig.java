package vn.nhom05.smartstore.config;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Ghi số tiền (BigDecimal) ra JSON dạng chuỗi để JS không làm tròn. */
@Configuration
public class WebConfig {
    @Bean
    SimpleModule decimalJson() {
        var module = new SimpleModule();
        module.addSerializer(BigDecimal.class, new JsonSerializer<>() {
            @Override
            public void serialize(BigDecimal value, JsonGenerator json, SerializerProvider provider)
                    throws IOException {
                json.writeString(value.setScale(2, RoundingMode.HALF_UP).toPlainString());
            }
        });
        return module;
    }
}
