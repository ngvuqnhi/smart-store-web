-- Sản phẩm yêu thích (như mục "Đã thích"): khách hàng lưu sản phẩm để xem lại sau. product_key là mã logic của catalog
-- (public.products), lưu dạng chữ và không có FK vì pipeline cấp lại khóa khi nạp lại. Mỗi sản phẩm lưu một lần.
CREATE TABLE app.favorites (
    user_id uuid NOT NULL REFERENCES app.users (id) ON DELETE CASCADE,
    product_key varchar(120) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, product_key)
);

CREATE INDEX favorites_user_time_idx ON app.favorites (user_id, created_at DESC);
