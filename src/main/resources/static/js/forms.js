'use strict';
// Phần dùng chung của các form tài khoản: kiểm tra dữ liệu, gửi form, gửi mã xác thực, nút hiện mật khẩu.
(() => {
    const api = window.storeApi;
    const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

    /** Lỗi gắn với một ô nhập: ô được đánh dấu và nhận focus. */
    class FieldError extends Error {
        constructor(field, message) {
            super(message);
            this.field = field;
        }
    }

    function normalizePhone(value) {
        let digits = String(value || '').replace(/[\s.()-]/g, '');
        if (digits.startsWith('+84')) digits = '0' + digits.slice(3);
        else if (digits.startsWith('84') && digits.length === 11) digits = '0' + digits.slice(2);
        return /^0[35789]\d{8}$/.test(digits) ? digits : null;
    }
    function required(field, message) {
        if (!String(field.value).trim()) throw new FieldError(field, message);
    }
    function checkEmail(field) {
        required(field, 'Nhập email để tiếp tục.');
        if (!EMAIL.test(field.value.trim())) {
            throw new FieldError(field, 'Email không hợp lệ. Ví dụ đúng: ten@gmail.com');
        }
    }
    function checkPhone(field) {
        required(field, 'Nhập số điện thoại để tiếp tục.');
        if (!normalizePhone(field.value)) {
            throw new FieldError(field, 'Số điện thoại không hợp lệ. Ví dụ đúng: 0912345678');
        }
    }
    /** Ô nhận cả email lẫn số điện thoại (đăng nhập, quên mật khẩu). */
    function checkIdentifier(field) {
        if (!EMAIL.test(field.value.trim()) && !normalizePhone(field.value)) {
            throw new FieldError(field, 'Nhập email (ten@gmail.com) hoặc số điện thoại (0912345678).');
        }
    }
    function checkCode(field) {
        if (!/^\d{6}$/.test(field.value.trim())) throw new FieldError(field, 'Nhập mã gồm 6 chữ số.');
    }
    /** Mật khẩu mới và ô nhập lại; `label` là "Mật khẩu" khi đăng ký, "Mật khẩu mới" khi đổi hoặc đặt lại. */
    function checkNewPassword(password, confirmation, label = 'Mật khẩu mới') {
        if (password.value.length < 8) throw new FieldError(password, label + ' cần ít nhất 8 ký tự.');
        if (password.value !== confirmation.value) {
            throw new FieldError(confirmation, 'Hai ' + label.toLowerCase() + ' chưa khớp.');
        }
    }
    const code = data => String(data.get('code')).trim();

    /** Gửi form bằng `submit(form, data)`: khóa nút khi đang gửi, lỗi hiện ở dòng trạng thái của form. */
    function handle(id, submit) {
        const form = document.getElementById(id);
        if (!form) return;
        form.addEventListener('input', event => {
            event.target.removeAttribute?.('aria-invalid');
            if (form.querySelector('.form-status.is-error')) api.formStatus(form, '', null);
        });
        form.addEventListener('submit', async event => {
            event.preventDefault();
            const button = form.querySelector('button[type=submit], button:not([type])');
            for (const field of form.querySelectorAll('[aria-invalid]')) field.removeAttribute('aria-invalid');
            api.formStatus(form, '', null);
            button.disabled = true;
            try {
                await submit(form, new FormData(form));
            } catch (error) {
                if (error instanceof FieldError) {
                    error.field.setAttribute('aria-invalid', 'true');
                    error.field.focus();
                }
                api.formStatus(form, error.message, 'error');
            } finally {
                button.disabled = false;
            }
        });
    }

    /** Email và SMS chưa gửi thật nên mã được trả về và hiện ngay trên trang. */
    function showRevealedCode(host, sent) {
        if (!host) return;
        host.hidden = !sent?.revealedCode;
        host.textContent = sent?.revealedCode
            ? 'Email và SMS chưa gửi thật nên mã hiện tại đây: mã gửi tới ' +
              (sent.target || 'bạn') +
              ' là ' +
              sent.revealedCode
            : '';
    }
    /** Khóa nút gửi lại mã trong `seconds` giây, đếm ngược trên nhãn nút. */
    function cooldown(button, seconds) {
        if (!button) return;
        const label = button.dataset.label || button.textContent;
        button.dataset.label = label;
        let left = Math.max(0, Math.round(seconds));
        const paint = () => {
            button.disabled = left > 0;
            button.textContent = left > 0 ? label + ' (' + left + 's)' : label;
        };
        paint();
        clearInterval(Number(button.dataset.timer || 0));
        if (left <= 0) return;
        const timer = setInterval(() => {
            left -= 1;
            paint();
            if (left <= 0) clearInterval(timer);
        }, 1000);
        button.dataset.timer = String(timer);
    }

    /**
     * Form nhập mã có nút [data-resend]: mã đã gửi được nhớ trong sessionStorage theo `key`, tải lại trang vẫn
     * thấy bước nhập mã và thời gian chờ gửi lại.
     */
    function codeForm(form, path, key) {
        const button = form.querySelector('[data-resend]');
        function showSent(sent) {
            const state = form.querySelector('[data-state]');
            if (state) state.textContent = 'Đã gửi mã tới ' + sent.target + '. Mã hết hạn sau 10 phút.';
            showRevealedCode(form.querySelector('[data-code-note]'), sent);
            for (const element of form.querySelectorAll('[data-code-step]')) element.hidden = false;
            button.classList.remove('button-primary');
            button.dataset.label = 'Gửi lại mã';
        }
        function stored() {
            try {
                const sent = JSON.parse(sessionStorage.getItem(key));
                return sent && Date.now() - sent.sentAt < sent.expiresInSeconds * 1000 ? sent : null;
            } catch {
                return null;
            }
        }
        async function send() {
            api.formStatus(form, '', null);
            try {
                const sent = await api.request(path, {method: 'POST', body: {channel: form.dataset.channel}});
                sessionStorage.setItem(key, JSON.stringify({...sent, sentAt: Date.now()}));
                showSent(sent);
                cooldown(button, sent.resendInSeconds);
                form.elements.code.focus();
            } catch (error) {
                api.formStatus(form, error.message, 'error');
                if (error.status === 429) {
                    const sent = stored();
                    if (sent) showSent(sent);
                    cooldown(button, Number(/(\d+) giây/.exec(error.message)?.[1] || 60));
                }
            }
        }
        const sent = stored();
        if (sent) {
            showSent(sent);
            cooldown(button, sent.resendInSeconds - (Date.now() - sent.sentAt) / 1000);
        }
        button.addEventListener('click', send);
        return {button, done: () => sessionStorage.removeItem(key)};
    }

    /** Nút con mắt cạnh mọi ô mật khẩu để hiện hoặc ẩn chữ đã gõ. */
    function addPasswordToggles() {
        for (const input of document.querySelectorAll('input[type=password]')) {
            if (input.parentElement.classList.contains('password-field')) continue;
            const wrap = api.element('span', undefined, 'password-field');
            input.before(wrap);
            const button = api.element('button', undefined, 'password-toggle');
            button.type = 'button';
            const update = () => {
                const shown = input.type === 'text';
                button.setAttribute('aria-label', shown ? 'Ẩn mật khẩu' : 'Hiện mật khẩu');
                button.setAttribute('aria-pressed', String(shown));
                button.replaceChildren(api.icon(shown ? 'eye-off' : 'eye'));
            };
            button.addEventListener('click', () => {
                input.type = input.type === 'password' ? 'text' : 'password';
                update();
                input.focus();
            });
            update();
            wrap.append(input, button);
        }
    }
    addPasswordToggles();

    window.storeForms = {
        FieldError,
        required,
        checkEmail,
        checkPhone,
        checkIdentifier,
        checkCode,
        checkNewPassword,
        code,
        handle,
        showRevealedCode,
        cooldown,
        codeForm,
    };
})();
