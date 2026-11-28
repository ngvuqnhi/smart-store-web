-- Xác thực tài khoản bằng mã gửi qua email và SMS: khi đăng ký, đổi email/số điện thoại và đặt lại mật khẩu khi quên.
-- Số điện thoại lưu dạng chuẩn 10 chữ số của Việt Nam (0912345678), duy nhất nếu có.
ALTER TABLE app.users ADD COLUMN phone varchar(15);
ALTER TABLE app.users ADD COLUMN email_verified_at timestamptz;
ALTER TABLE app.users ADD COLUMN phone_verified_at timestamptz;

CREATE UNIQUE INDEX users_phone_uq ON app.users (phone) WHERE phone IS NOT NULL;

-- Tài khoản tạo trước khi có xác thực: coi như đã xác thực email; số điện thoại thêm sau ở trang cá nhân.
UPDATE app.users SET email_verified_at = created_at WHERE email_verified_at IS NULL;

-- Mỗi lần gửi một mã: chỉ lưu bản băm, hết hạn sau vài phút, giới hạn số lần nhập sai. target là email/số điện thoại
-- nhận mã (với đổi email/số điện thoại là địa chỉ mới, chỉ ghi vào users khi xác nhận đúng mã).
CREATE TABLE app.verification_codes (
    id uuid NOT NULL DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES app.users (id) ON DELETE CASCADE,
    purpose varchar(20) NOT NULL,
    channel varchar(10) NOT NULL,
    target varchar(160) NOT NULL,
    code_hash varchar(100) NOT NULL,
    attempts smallint NOT NULL DEFAULT 0,
    expires_at timestamptz NOT NULL,
    used_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (id),
    CHECK (purpose IN ('VERIFY_EMAIL', 'VERIFY_PHONE', 'RESET_PASSWORD', 'CHANGE_EMAIL', 'CHANGE_PHONE')),
    CHECK (channel IN ('EMAIL', 'SMS')),
    CHECK (attempts >= 0)
);

CREATE INDEX verification_codes_user_purpose_idx ON app.verification_codes (user_id, purpose, created_at);
