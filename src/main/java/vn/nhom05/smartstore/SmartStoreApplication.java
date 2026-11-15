package vn.nhom05.smartstore;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/** @EnableScheduling: làm mới chỉ mục catalog định kỳ (CatalogIndex). */
@SpringBootApplication
@EnableScheduling
public class SmartStoreApplication {
    public static void main(String[] args) {
        SpringApplication.run(SmartStoreApplication.class, args);
    }
}
