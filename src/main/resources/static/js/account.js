'use strict';
(async () => {
    const api = window.storeApi;
    // Chỉ dùng đường dẫn nội bộ làm link ("//host" sẽ dẫn ra trang khác).
    const internalPath = path => (typeof path === 'string' && /^\/(?!\/)/.test(path) ? path : null);
    // Đổi sự kiện thô (page_view, add_to_cart...) thành câu người dùng hiểu được.
    function describeEvent(event) {
        const product = event.productName || 'một sản phẩm';
        const productLink = event.productId ? '/products/' + encodeURIComponent(event.productId) : null;
        const query = event.payload?.query || '';
        switch (event.type) {
            case 'product_view':
                return {text: 'Xem sản phẩm ' + product, href: productLink};
            case 'add_to_cart':
                return {
                    text: 'Thêm ' + product + (event.supplierName ? ' của ' + event.supplierName : '') + ' vào giỏ',
                    href: productLink,
                };
            case 'outbound_click':
                return {
                    text: 'Mở trang ' + (event.supplierName || 'nhà bán') + ' để xem ' + product,
                    href: productLink,
                };
            case 'search':
                return {text: 'Tìm kiếm “' + query + '”', href: '/products?q=' + encodeURIComponent(query)};
            case 'recommendation_view':
                return {text: 'Xem gợi ý sản phẩm theo nhu cầu', href: '/recommendations'};
            case 'chatbot_open':
                return {text: 'Mở trợ lý mua sắm', href: null};
            case 'page_view': {
                // Tiêu đề trang có dạng "Khám phá sản phẩm | Lakehouse Supplier AI"; chỉ giữ phần đầu.
                const title = String(event.payload?.title || '').split(' | ')[0];
                return {text: 'Xem trang ' + (title || event.path || ''), href: internalPath(event.path)};
            }
            default:
                return {text: 'Hoạt động khác', href: null};
        }
    }
    // Mở trang sản phẩm hay tìm kiếm sinh ra cả page_view lẫn sự kiện chi tiết; chỉ hiện sự kiện chi tiết.
    function duplicatePageView(event, events) {
        if (event.type !== 'page_view') return false;
        const time = new Date(event.occurredAt).getTime();
        return events.some(
            other =>
                other.type !== 'page_view' &&
                other.path === event.path &&
                Math.abs(new Date(other.occurredAt).getTime() - time) < 5000,
        );
    }
    function activityTime(iso) {
        const date = new Date(iso);
        return (
            date.toLocaleTimeString('vi-VN', {hour: '2-digit', minute: '2-digit'}) +
            ' · ' +
            date.toLocaleDateString('vi-VN')
        );
    }
    // Một dòng tóm tắt bấm được: tiêu đề đậm, dòng phụ nhỏ, chữ hành động bên phải.
    function historyToggle(title, meta, action) {
        const button = api.element('button', undefined, 'history-toggle');
        button.type = 'button';
        const text = api.element('span');
        text.append(api.element('span', title, 'history-title'), api.element('span', meta, 'history-meta'));
        button.append(text, api.element('span', action, 'history-action'));
        return button;
    }
    function emptyState(text, linkText, href) {
        const paragraph = api.element('p', text, 'history-empty');
        if (linkText) {
            const link = api.element('a', linkText);
            link.href = href;
            paragraph.append(link);
        }
        return paragraph;
    }
    function recommendationItem(request) {
        const budget = request.max_budget == null ? 'mọi mức giá' : 'tối đa ' + api.money(request.max_budget);
        const meta = [activityTime(request.requested_at), request.item_count + ' gợi ý'];
        if (request.needs_text) meta.push('“' + request.needs_text + '”');
        const item = api.element('div', undefined, 'history-item');
        // Có mã danh mục mà không còn tên: danh mục đã bị đổi/gỡ khi pipeline nạp lại, không phải "mọi danh mục".
        const category =
            request.category_name || (request.category_id ? 'Danh mục không còn trong catalog' : 'Mọi danh mục');
        const toggle = historyToggle(category + ' · ' + budget, meta.join(' · '), 'Xem kết quả');
        toggle.setAttribute('aria-expanded', 'false');
        const action = toggle.querySelector('.history-action');
        let results = null;
        toggle.addEventListener('click', async () => {
            if (results) {
                results.hidden = !results.hidden;
            } else {
                if (toggle.disabled) return;
                toggle.disabled = true; // chặn bấm đúp tạo hai danh sách kết quả
                try {
                    const detail = await api.request('/api/v1/recommendations/' + request.id);
                    // eslint-disable-next-line require-atomic-updates -- toggle.disabled bảo đảm chỉ một lần tải chạy
                    results = api.element('ol', undefined, 'history-results');
                    for (const result of detail.items) {
                        const li = api.element('li');
                        // Listing đã bị gỡ khỏi catalog thì không còn tên/mã sản phẩm/nhà bán: ghi rõ, không tạo
                        // link tới trang không tồn tại và không hiện chữ "null".
                        const name = result.product_name || 'Sản phẩm không còn bán';
                        const link = api.element(result.product_id ? 'a' : 'span', name);
                        if (result.product_id) link.href = '/products/' + encodeURIComponent(result.product_id);
                        const where = [result.supplier_name, api.money(result.price_snapshot)].filter(Boolean);
                        li.append(link, api.element('span', ' · ' + where.join(' · '), 'muted'));
                        results.append(li);
                    }
                    if (!detail.items.length) results.append(api.element('li', 'Không có lựa chọn phù hợp.'));
                    item.append(results);
                } catch (error) {
                    window.storeToast?.(error.message);
                    return;
                } finally {
                    toggle.disabled = false;
                }
            }
            toggle.setAttribute('aria-expanded', String(!results.hidden));
            action.textContent = results.hidden ? 'Xem kết quả' : 'Thu gọn';
        });
        item.append(toggle);
        return item;
    }
    function conversationItem(conversation) {
        const item = api.element('div', undefined, 'history-item');
        const toggle = historyToggle(
            conversation.title || 'Hội thoại',
            'Cập nhật ' + activityTime(conversation.updated_at),
            'Mở trong trợ lý',
        );
        toggle.addEventListener('click', () =>
            window.storeOpenConversation?.(conversation.id).catch(error => window.storeToast?.(error.message)),
        );
        item.append(toggle);
        return item;
    }
    // Nút con mắt trong mọi ô mật khẩu: bấm để xem lại đã nhập gì, bấm lần nữa để ẩn.
    function eyeIcon(name) {
        const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
        svg.setAttribute('class', 'icon');
        svg.setAttribute('aria-hidden', 'true');
        const use = document.createElementNS('http://www.w3.org/2000/svg', 'use');
        use.setAttribute('href', '/images/icons.svg#' + name);
        svg.append(use);
        return svg;
    }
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
                button.replaceChildren(eyeIcon(shown ? 'eye-off' : 'eye'));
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
    try {
        await api.ready;
        // Khung thông báo của form: lỗi (đỏ, đọc ngay bằng trình đọc màn hình) hoặc thành công (xanh).
        function setStatus(form, text, kind) {
            const status = form.querySelector('.form-status');
            if (!status) return;
            status.textContent = text;
            status.classList.toggle('is-error', kind === 'error');
            status.classList.toggle('is-success', kind === 'success');
            status.setAttribute('role', kind === 'error' ? 'alert' : 'status');
        }
        // Lỗi nhập liệu gắn với một ô cụ thể: đánh dấu ô đó và đưa con trỏ vào.
        class FieldError extends Error {
            constructor(field, message) {
                super(message);
                this.field = field;
            }
        }
        const emailPattern = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
        function checkEmail(form) {
            const email = form.elements.email;
            if (!email.value.trim()) throw new FieldError(email, 'Nhập email để tiếp tục.');
            if (!emailPattern.test(email.value.trim())) {
                throw new FieldError(email, 'Email không hợp lệ. Ví dụ đúng: ten@gmail.com');
            }
        }
        // Số di động Việt Nam về dạng 0912345678 như server; không hợp lệ thì null.
        function normalizePhone(value) {
            let digits = String(value || '').replace(/[\s.()-]/g, '');
            if (digits.startsWith('+84')) digits = '0' + digits.slice(3);
            else if (digits.startsWith('84') && digits.length === 11) digits = '0' + digits.slice(2);
            return /^0[35789]\d{8}$/.test(digits) ? digits : null;
        }
        function checkPhone(field) {
            if (!field.value.trim()) throw new FieldError(field, 'Nhập số điện thoại để tiếp tục.');
            if (!normalizePhone(field.value)) {
                throw new FieldError(field, 'Số điện thoại không hợp lệ. Ví dụ đúng: 0912345678');
            }
        }
        function checkCode(field) {
            if (!/^\d{6}$/.test(field.value.trim())) throw new FieldError(field, 'Nhập mã gồm 6 chữ số.');
        }
        // Chưa gửi email/SMS thật: server trả kèm mã (revealedCode, khi bật app.verification.reveal-code) để hiện trên trang.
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
        // Nút "Gửi lại mã" bị khóa trong thời gian chờ, kèm đếm ngược.
        function cooldown(button, seconds) {
            if (!button) return;
            const label = button.dataset.label || button.textContent;
            button.dataset.label = label;
            let left = Math.max(0, Math.round(seconds));
            button.disabled = left > 0;
            button.textContent = left > 0 ? label + ' (' + left + 's)' : label;
            clearInterval(Number(button.dataset.timer || 0));
            if (left <= 0) return;
            const timer = setInterval(() => {
                left -= 1;
                button.textContent = left > 0 ? label + ' (' + left + 's)' : label;
                if (left <= 0) {
                    button.disabled = false;
                    clearInterval(timer);
                }
            }, 1000);
            button.dataset.timer = String(timer);
        }
        function formHandler(id, fn) {
            const form = document.getElementById(id);
            if (!form) return;
            // Gõ lại vào bất kỳ ô nào thì bỏ thông báo lỗi cũ.
            form.addEventListener('input', event => {
                event.target.removeAttribute?.('aria-invalid');
                if (form.querySelector('.form-status.is-error')) setStatus(form, '', null);
            });
            form.addEventListener('submit', async event => {
                event.preventDefault();
                const button = form.querySelector('button[type=submit], button:not([type])');
                for (const field of form.querySelectorAll('[aria-invalid]')) field.removeAttribute('aria-invalid');
                setStatus(form, '', null);
                button.disabled = true;
                try {
                    await fn(form, new FormData(form));
                } catch (error) {
                    if (error instanceof FieldError) {
                        error.field.setAttribute('aria-invalid', 'true');
                        error.field.focus();
                    }
                    setStatus(form, error.message, 'error');
                } finally {
                    button.disabled = false;
                }
            });
        }
        // Đã gửi mã: hiện ô nhập mã và nút Xác nhận; nút gửi thành nút phụ "Gửi lại mã".
        function showSent(f, sent) {
            const state = f.querySelector('[data-state]');
            if (state) state.textContent = 'Đã gửi mã tới ' + sent.target + '. Mã hết hạn sau 10 phút.';
            showRevealedCode(f.querySelector('[data-code-note]'), sent);
            for (const element of f.querySelectorAll('[data-code-step]')) element.hidden = false;
            const button = f.querySelector('[data-resend]');
            button.classList.remove('button-primary');
            button.dataset.label = 'Gửi lại mã';
        }
        // Mã đã gửi trong phiên trình duyệt này và còn hạn (để tải lại trang vẫn thấy mã).
        function storedCode(key) {
            try {
                const sent = JSON.parse(sessionStorage.getItem(key));
                return sent && Date.now() - sent.sentAt < sent.expiresInSeconds * 1000 ? sent : null;
            } catch {
                return null;
            }
        }
        // Gửi mã qua kênh của form (EMAIL/SMS) tới địa chỉ hiện tại của tài khoản: trang /verify hoặc mục xác thực ở hồ sơ.
        async function sendCode(f, path, key) {
            const button = f.querySelector('[data-resend]');
            setStatus(f, '', null);
            try {
                const sent = await api.request(path, {method: 'POST', body: {channel: f.dataset.channel}});
                sessionStorage.setItem(key, JSON.stringify({...sent, sentAt: Date.now()}));
                showSent(f, sent);
                cooldown(button, sent.resendInSeconds);
                f.elements.code.focus();
            } catch (error) {
                setStatus(f, error.message, 'error');
                // Vừa gửi trước đó (tải lại trang, tab khác): hiện lại mã đã nhận nếu còn.
                if (error.status === 429) {
                    const sent = storedCode(key);
                    if (sent) showSent(f, sent);
                    cooldown(button, Number(/(\d+) giây/.exec(error.message)?.[1] || 60));
                }
            }
        }
        // Trang /verify: người dùng chọn nhận mã qua email hoặc SMS; xác thực xong một kênh là đã được đăng nhập.
        async function setupVerifyPage() {
            const steps = document.getElementById('verify-steps');
            if (!steps) return;
            let status;
            try {
                status = await api.request('/api/v1/auth/verification');
            } catch (error) {
                if (error.status !== 401) throw error;
                steps.hidden = true;
                document.getElementById('verify-missing').hidden = false;
                return;
            }
            for (const f of steps.querySelectorAll('form[data-channel]')) {
                const target = f.dataset.channel === 'EMAIL' ? status.email : status.phone || '';
                // Nhớ mã theo kênh và địa chỉ nhận, để tài khoản đăng ký sau trong cùng tab không thấy mã của tài khoản trước.
                const key = 'verify-code-' + f.dataset.channel + ':' + target;
                f.querySelector('[data-target]').textContent = target;
                const sent = storedCode(key);
                if (sent) {
                    showSent(f, sent);
                    cooldown(
                        f.querySelector('[data-resend]'),
                        sent.resendInSeconds - (Date.now() - sent.sentAt) / 1000,
                    );
                }
                f.querySelector('[data-resend]').addEventListener('click', () =>
                    sendCode(f, '/api/v1/auth/verification/send', key),
                );
                formHandler(f.id, async (form, data) => {
                    checkCode(form.elements.code);
                    const result = await api.request('/api/v1/auth/verification/confirm', {
                        method: 'POST',
                        body: {channel: form.dataset.channel, code: String(data.get('code')).trim()},
                    });
                    sessionStorage.removeItem(key);
                    if (result.authenticated) {
                        api.navigate(api.landing(result));
                        return;
                    }
                    // Đã xác thực nhưng không đăng nhập được: tài khoản đang bị khóa.
                    throw new Error('Đã xác thực nhưng tài khoản đang bị khóa. Hãy liên hệ quản trị viên.');
                });
            }
        }
        // Trang quên mật khẩu: bước 1 gửi mã tới email/số điện thoại, bước 2 nhập mã và mật khẩu mới.
        function setupForgotPassword() {
            const requestForm = document.getElementById('forgot-request-form');
            const resetForm = document.getElementById('forgot-reset-form');
            if (!requestForm || !resetForm) return;
            let identifier = '';
            async function request() {
                const result = await api.request('/api/v1/auth/password-reset/request', {
                    method: 'POST',
                    body: {identifier},
                });
                resetForm.hidden = false;
                showRevealedCode(resetForm.querySelector('[data-code-note]'), {
                    target: identifier,
                    revealedCode: result.revealedCode,
                });
                // Câu chung (không lộ tài khoản có tồn tại hay không) nằm ngay dưới nút "Gửi mã".
                setStatus(requestForm, result.message, 'success');
                setStatus(resetForm, '', null);
                cooldown(resetForm.querySelector('[data-resend]'), result.resendInSeconds || 60);
            }
            formHandler('forgot-request-form', async f => {
                const field = f.elements.identifier;
                if (!emailPattern.test(field.value.trim()) && !normalizePhone(field.value)) {
                    throw new FieldError(field, 'Nhập email (ten@gmail.com) hoặc số điện thoại (0912345678).');
                }
                identifier = field.value.trim();
                await request();
                resetForm.elements.code.focus();
            });
            resetForm
                .querySelector('[data-resend]')
                .addEventListener('click', () =>
                    request().catch(error => setStatus(resetForm, error.message, 'error')),
                );
            formHandler('forgot-reset-form', async (f, data) => {
                checkCode(f.elements.code);
                if (String(data.get('newPassword')).length < 8) {
                    throw new FieldError(f.elements.newPassword, 'Mật khẩu mới cần ít nhất 8 ký tự.');
                }
                if (data.get('newPassword') !== data.get('confirmPassword')) {
                    throw new FieldError(f.elements.confirmPassword, 'Hai mật khẩu mới chưa khớp.');
                }
                await api.request('/api/v1/auth/password-reset/confirm', {
                    method: 'POST',
                    body: {
                        identifier,
                        code: String(data.get('code')).trim(),
                        newPassword: data.get('newPassword'),
                        confirmPassword: data.get('confirmPassword'),
                    },
                });
                api.navigate('/login?reset=1');
            });
        }
        formHandler('login-form', async (form, data) => {
            // Ô "email" nhận email hoặc số điện thoại.
            const identifier = form.elements.email;
            if (!identifier.value.trim()) {
                throw new FieldError(identifier, 'Nhập email hoặc số điện thoại để tiếp tục.');
            }
            if (!emailPattern.test(identifier.value.trim()) && !normalizePhone(identifier.value)) {
                throw new FieldError(identifier, 'Nhập email (ten@gmail.com) hoặc số điện thoại (0912345678).');
            }
            if (!data.get('password')) throw new FieldError(form.elements.password, 'Nhập mật khẩu để đăng nhập.');
            let result;
            try {
                result = await api.request('/api/v1/auth/login', {method: 'POST', body: new URLSearchParams(data)});
            } catch (error) {
                // Mật khẩu đúng nhưng chưa xác thực email/số điện thoại: sang bước nhập mã.
                if (error.status === 403 && error.data?.verificationRequired) {
                    api.navigate('/verify');
                    return;
                }
                throw error;
            }
            // Quản trị viên vào thẳng trang quản trị; khách hàng vào trang cá nhân (hoặc khảo sát nếu chưa làm).
            api.navigate(api.landing(result));
        });
        const loginForm = document.getElementById('login-form');
        if (loginForm && new URLSearchParams(location.search).has('registered')) {
            setStatus(loginForm, 'Tạo tài khoản thành công. Hãy đăng nhập để tiếp tục.', 'success');
        }
        if (loginForm && new URLSearchParams(location.search).has('reset')) {
            setStatus(loginForm, 'Đã đặt lại mật khẩu. Hãy đăng nhập bằng mật khẩu mới.', 'success');
        }
        formHandler('register-form', async (form, data) => {
            checkEmail(form);
            checkPhone(form.elements.phone);
            if (String(data.get('password')).length < 8) {
                throw new FieldError(form.elements.password, 'Mật khẩu cần ít nhất 8 ký tự.');
            }
            if (data.get('password') !== data.get('confirmation')) {
                throw new FieldError(form.elements.confirmation, 'Hai mật khẩu chưa khớp.');
            }
            await api.request('/api/v1/auth/register', {
                method: 'POST',
                body: {
                    email: data.get('email'),
                    phone: data.get('phone'),
                    password: data.get('password'),
                    fullName: data.get('fullName'),
                },
            });
            // Tài khoản chưa dùng được cho tới khi nhập đúng mã gửi tới email hoặc số điện thoại.
            api.navigate('/verify');
        });
        await setupVerifyPage();
        setupForgotPassword();
        const loginLink = document.querySelector('.login-link');
        if (api.state.user && loginLink) {
            loginLink.href = '/profile';
            loginLink.textContent = 'Tài khoản';
        }
        const adminLink = document.querySelector('.admin-link');
        if (adminLink) adminLink.hidden = api.state.user?.role !== 'ADMIN';
        // Trang cá nhân: email, số điện thoại (kèm trạng thái xác thực) và mật khẩu; mỗi mục có nút sang trang riêng.
        function showAccount(user) {
            const rows = document.getElementById('account-rows');
            if (!rows) return;
            const badge = (element, verified) => {
                element.textContent = verified ? 'Đã xác thực' : 'Chưa xác thực';
                element.classList.toggle('is-verified', verified);
            };
            rows.querySelector('[data-account-email]').textContent = user.email;
            badge(rows.querySelector('[data-email-badge]'), user.emailVerified);
            rows.querySelector('[data-email-verify]').hidden = user.emailVerified;
            rows.querySelector('[data-account-phone]').textContent = user.phone || 'Chưa có';
            const phoneBadge = rows.querySelector('[data-phone-badge]');
            phoneBadge.hidden = !user.phone;
            if (user.phone) badge(phoneBadge, user.phoneVerified);
            rows.querySelector('[data-phone-verify]').hidden = !user.phone || user.phoneVerified;
            const change = rows.querySelector('[data-phone-change]');
            change.textContent = user.phone ? 'Đổi' : 'Thêm số';
            change.setAttribute('aria-label', user.phone ? 'Đổi số điện thoại' : 'Thêm số điện thoại');
            // Vừa đổi/xác thực ở trang riêng xong: báo kết quả một lần rồi bỏ tham số khỏi địa chỉ.
            const messages = {
                email: 'Đã đổi email. Lần đăng nhập sau dùng ' + user.email + '.',
                phone: 'Đã lưu số điện thoại ' + user.phone + '. Có thể dùng số này để đăng nhập và lấy lại mật khẩu.',
                password: 'Đã đổi mật khẩu. Lần đăng nhập sau dùng mật khẩu mới.',
                'verified-email': 'Đã xác thực email.',
                'verified-sms': 'Đã xác thực số điện thoại.',
                preferences: 'Đã lưu sở thích mua sắm. Trợ lý dùng câu trả lời mới từ lượt tư vấn tiếp theo.',
            };
            const changed = new URLSearchParams(location.search).get('changed');
            if (Object.hasOwn(messages, changed)) {
                setStatus(rows, messages[changed], 'success');
                history.replaceState(null, '', location.pathname);
            }
        }
        // Trang xác thực nốt email/số điện thoại (/profile/verify?channel=EMAIL|SMS) khi đã đăng nhập bằng kênh kia.
        function setupContactVerify(user) {
            const verify = document.getElementById('contact-verify-form');
            if (!verify) return;
            const channel = new URLSearchParams(location.search).get('channel') === 'SMS' ? 'SMS' : 'EMAIL';
            const email = channel === 'EMAIL';
            const state = verify.querySelector('[data-state]');
            const title = document.querySelector('[data-edit-title]');
            if (title) title.textContent = email ? 'Xác thực email' : 'Xác thực số điện thoại';
            if (!email && !user.phone) {
                state.textContent = 'Tài khoản chưa có số điện thoại. Thêm số ở trang cá nhân.';
                return;
            }
            if (email ? user.emailVerified : user.phoneVerified) {
                state.textContent = (email ? 'Email ' + user.email : 'Số ' + user.phone) + ' đã được xác thực.';
                return;
            }
            verify.dataset.channel = channel;
            state.textContent = email
                ? 'Gửi mã 6 chữ số tới ' + user.email + ' để xác thực, sau này lấy lại mật khẩu qua email được.'
                : 'Gửi mã 6 chữ số qua SMS tới ' + user.phone + ' để xác thực, sau này lấy lại mật khẩu bằng SMS được.';
            const button = verify.querySelector('[data-resend]');
            button.hidden = false;
            button.textContent = email ? 'Gửi mã tới email' : 'Gửi mã SMS';
            const key = 'profile-verify-' + user.id + ':' + channel;
            const sent = storedCode(key);
            if (sent) {
                showSent(verify, sent);
                cooldown(button, sent.resendInSeconds - (Date.now() - sent.sentAt) / 1000);
            }
            button.addEventListener('click', () => sendCode(verify, '/api/v1/me/verification/send', key));
            formHandler('contact-verify-form', async (f, data) => {
                checkCode(f.elements.code);
                await api.request('/api/v1/me/verification/confirm', {
                    method: 'POST',
                    body: {channel, code: String(data.get('code')).trim()},
                });
                sessionStorage.removeItem(key);
                api.navigate('/profile?changed=verified-' + channel.toLowerCase());
            });
        }
        // Trang đổi email/số điện thoại: bước 1 gửi mã tới địa chỉ mới, bước 2 nhập mã mới đổi thật, rồi về hồ sơ.
        function twoStepChange(startId, confirmId, path, field, check) {
            const confirmForm = document.getElementById(confirmId);
            if (!confirmForm) return;
            formHandler(startId, async (f, data) => {
                check(f);
                if (!data.get('currentPassword')) {
                    throw new FieldError(f.elements.currentPassword, 'Nhập mật khẩu hiện tại.');
                }
                const sent = await api.request(path, {
                    method: 'PUT',
                    body: {[field]: data.get(field), currentPassword: data.get('currentPassword')},
                });
                f.elements.currentPassword.value = '';
                setStatus(f, '', null);
                confirmForm.hidden = false;
                showRevealedCode(confirmForm.querySelector('[data-code-note]'), sent);
                setStatus(confirmForm, 'Đã gửi mã tới ' + sent.target + '. Nhập mã để hoàn tất.', 'success');
                confirmForm.elements.code.focus();
            });
            formHandler(confirmId, async (f, data) => {
                checkCode(f.elements.code);
                await api.request(path + '/confirm', {
                    method: 'POST',
                    body: {code: String(data.get('code')).trim()},
                });
                api.navigate('/profile?changed=' + field);
            });
        }
        if (api.state.user) {
            twoStepChange('email-form', 'email-confirm-form', '/api/v1/me/email', 'email', checkEmail);
            twoStepChange('phone-form', 'phone-confirm-form', '/api/v1/me/phone', 'phone', f =>
                checkPhone(f.elements.phone),
            );
            const phoneTitle = document.getElementById('phone-form') && document.querySelector('[data-edit-title]');
            if (phoneTitle && !api.state.user.phone) phoneTitle.textContent = 'Thêm số điện thoại';
            formHandler('password-form', async (f, data) => {
                if (!data.get('currentPassword')) {
                    throw new FieldError(f.elements.currentPassword, 'Nhập mật khẩu hiện tại.');
                }
                if (String(data.get('newPassword')).length < 8) {
                    throw new FieldError(f.elements.newPassword, 'Mật khẩu mới cần ít nhất 8 ký tự.');
                }
                if (data.get('newPassword') !== data.get('confirmPassword')) {
                    throw new FieldError(f.elements.confirmPassword, 'Hai mật khẩu mới chưa khớp.');
                }
                await api.request('/api/v1/me/password', {
                    method: 'PUT',
                    body: {
                        currentPassword: data.get('currentPassword'),
                        newPassword: data.get('newPassword'),
                        confirmPassword: data.get('confirmPassword'),
                    },
                });
                api.navigate('/profile?changed=password');
            });
            setupContactVerify(api.state.user);
        }
        const form = document.getElementById('profile-form');
        if (form && api.state.user) {
            showAccount(api.state.user);
            form.elements.fullName.value = api.state.user.fullName || '';
            form.elements.trackingOptOut.checked = api.state.user.trackingOptOut;
            if (api.isAdmin()) {
                // Admin không dùng chức năng mua sắm nên không có lịch sử, đề xuất, hội thoại hay tùy chọn ghi nhận.
                form.elements.trackingOptOut.closest('label').hidden = true;
                form.querySelector('.profile-note')?.remove();
                for (const id of ['activity-list', 'recommendation-history', 'conversation-history']) {
                    const section = document.getElementById(id)?.closest('section');
                    if (section) section.hidden = true;
                }
                const note = api.element(
                    'p',
                    'Tài khoản quản trị chỉ dùng để xem cửa hàng. Quản lý tài khoản và dữ liệu tại ',
                    'muted admin-profile-note',
                );
                const link = api.element('a', 'trang quản trị');
                link.href = '/admin';
                note.append(link, '.');
                form.querySelector('.profile-actions, button')?.before(note);
            }
            formHandler('profile-form', async (f, data) => {
                api.state.user = await api.request('/api/v1/me', {
                    method: 'PATCH',
                    body: {fullName: data.get('fullName'), trackingOptOut: f.elements.trackingOptOut.checked},
                });
                setStatus(f, 'Đã lưu hồ sơ.', 'success');
            });
            document.getElementById('logout-button').addEventListener('click', async () => {
                await api.request('/api/v1/auth/logout', {method: 'POST'});
                location.href = '/login';
            });
            if (api.isAdmin()) return; // các mục lịch sử bên dưới chỉ dành cho khách hàng
            const events = await api.request('/api/v1/me/events');
            const activity = document.getElementById('activity-list');
            // Lượt mở trang cá nhân và các trang đổi email/số/mật khẩu không giúp người dùng nhớ lại gì nên không hiện.
            const shown = events.filter(
                event =>
                    !duplicatePageView(event, events) &&
                    !(event.type === 'page_view' && /^\/(profile|onboarding)(\/|$)/.test(event.path)),
            );
            for (const event of shown) {
                const {text, href} = describeEvent(event);
                const item = api.element('li', undefined, 'activity-item');
                const label = api.element(href ? 'a' : 'span', text);
                if (href) label.href = href;
                item.append(label, api.element('span', activityTime(event.occurredAt), 'muted activity-time'));
                activity.append(item);
            }
            if (!shown.length) activity.append(api.element('li', 'Chưa có hoạt động.'));
            const requests = await api.request('/api/v1/recommendations');
            const history = document.getElementById('recommendation-history');
            for (const request of requests) history.append(recommendationItem(request));
            if (!requests.length) {
                history.append(emptyState('Chưa có yêu cầu đề xuất nào. ', 'Thử trang Đề xuất AI', '/recommendations'));
            }
            const conversations = await api.request('/api/v1/conversations');
            const chatHistory = document.getElementById('conversation-history');
            for (const conversation of conversations) chatHistory.append(conversationItem(conversation));
            if (!conversations.length) {
                chatHistory.append(emptyState('Chưa có hội thoại nào. Bấm "Trợ lý" ở góc dưới bên phải để bắt đầu.'));
            }
        }
    } catch (error) {
        window.storeToast?.(error.message);
    }
})();
