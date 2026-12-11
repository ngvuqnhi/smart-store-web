-- CHỈ DEV/TEST. Catalog thật trên Neon có cột gold_key (khoá Gold dạng sha256) ở products và product_listings;
-- nhóm AI trả đúng khoá này làm product_id và offer.listing_key. Bản mô phỏng tạo khoá giả cùng dạng 64 ký tự hex.
ALTER TABLE public.products ADD COLUMN gold_key text;
ALTER TABLE public.product_listings ADD COLUMN gold_key text;
UPDATE public.products SET gold_key = encode(sha256(convert_to('product:' || product_key, 'UTF8')), 'hex');
UPDATE public.product_listings SET gold_key = encode(sha256(convert_to('listing:' || listing_key, 'UTF8')), 'hex');
