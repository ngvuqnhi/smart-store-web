package vn.nhom05.smartstore.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Selects the isolated serving catalog for dev/test or Supabase public in production. */
@Component
public class CatalogSchema {
    private final String name;

    public CatalogSchema(@Value("${app.catalog-schema:public}") String name) {
        if (!name.equals("public") && !name.equals("serving")) {
            throw new IllegalArgumentException("app.catalog-schema must be public or serving");
        }
        this.name = name;
    }

    public String name() {
        return name;
    }
}
