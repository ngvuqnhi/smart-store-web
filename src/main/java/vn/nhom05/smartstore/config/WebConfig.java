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

@Configuration
public class WebConfig {
    /**
     * Số thập phân (tiền VND, điểm) gửi qua JSON dạng chuỗi để trình duyệt không mất chính xác, luôn đúng 2 số lẻ và không
     * dùng dạng mũ ("1690000.00", không phải "1690000.0000" hay "1.69E+6") dù nguồn ghi bao nhiêu số lẻ.
     */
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
