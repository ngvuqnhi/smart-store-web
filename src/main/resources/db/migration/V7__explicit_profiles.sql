-- Hồ sơ sở thích (Explicit Profile v1): người dùng tự chọn trong khảo sát 4 câu sau khi tạo tài khoản và sửa lại được ở
-- trang cá nhân. AI chỉ dùng làm ngữ cảnh mềm (cách hỏi, chủ đề so sánh, ưu tiên nhẹ), không phải bộ lọc bắt buộc.
-- Mỗi tài khoản tối đa một hồ sơ; chưa có dòng nghĩa là chưa làm khảo sát. Các mảng giữ thứ tự chọn: lĩnh vực đầu tiên
-- là chính, thứ hai là phụ. Mã danh mục/thương hiệu lấy từ catalog lúc lưu; profile_version tăng sau mỗi lần lưu.
CREATE TABLE app.explicit_profiles (
    user_id uuid NOT NULL REFERENCES app.users (id) ON DELETE CASCADE,
    domains jsonb NOT NULL,
    preferred_brands jsonb NOT NULL DEFAULT '[]'::jsonb,
    preferred_categories jsonb NOT NULL DEFAULT '[]'::jsonb,
    budget_band varchar(20),
    profile_version integer NOT NULL DEFAULT 1,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id),
    CHECK (jsonb_typeof(domains) = 'array' AND jsonb_array_length(domains) BETWEEN 1 AND 2),
    CHECK (jsonb_typeof(preferred_brands) = 'array' AND jsonb_array_length(preferred_brands) <= 3),
    CHECK (jsonb_typeof(preferred_categories) = 'array' AND jsonb_array_length(preferred_categories) <= 4),
    CHECK (budget_band IN ('under_10m', '10m_15m', '15m_20m', '20m_30m', '30m_50m', 'over_50m', 'flexible')),
    CHECK (profile_version > 0)
);
