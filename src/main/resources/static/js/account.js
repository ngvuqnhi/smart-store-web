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
        formHandler('login-form', async (form, data) => {
            checkEmail(form);
            if (!data.get('password')) throw new FieldError(form.elements.password, 'Nhập mật khẩu để đăng nhập.');
            const result = await api.request('/api/v1/auth/login', {method: 'POST', body: new URLSearchParams(data)});
            // Quản trị viên vào thẳng trang quản trị; khách hàng vào trang cá nhân.
            api.navigate(result?.role === 'ADMIN' ? '/admin' : '/profile');
        });
        const loginForm = document.getElementById('login-form');
        if (loginForm && new URLSearchParams(location.search).has('registered')) {
            setStatus(loginForm, 'Tạo tài khoản thành công. Hãy đăng nhập để tiếp tục.', 'success');
        }
        formHandler('register-form', async (form, data) => {
            checkEmail(form);
            if (String(data.get('password')).length < 8) {
                throw new FieldError(form.elements.password, 'Mật khẩu cần ít nhất 8 ký tự.');
            }
            if (data.get('password') !== data.get('confirmation')) {
                throw new FieldError(form.elements.confirmation, 'Hai mật khẩu chưa khớp.');
            }
            await api.request('/api/v1/auth/register', {
                method: 'POST',
                body: {email: data.get('email'), password: data.get('password'), fullName: data.get('fullName')},
            });
            api.navigate('/login?registered=1');
        });
        const loginLink = document.querySelector('.login-link');
        if (api.state.user && loginLink) {
            loginLink.href = '/profile';
            loginLink.textContent = 'Tài khoản';
        }
        const adminLink = document.querySelector('.admin-link');
        if (adminLink) adminLink.hidden = api.state.user?.role !== 'ADMIN';
        const form = document.getElementById('profile-form');
        if (form && api.state.user) {
            form.elements.email.value = api.state.user.email;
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
            // Lượt mở chính trang cá nhân không giúp người dùng nhớ lại gì nên không hiện.
            const shown = events.filter(
                event =>
                    !duplicatePageView(event, events) && !(event.type === 'page_view' && event.path === '/profile'),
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
