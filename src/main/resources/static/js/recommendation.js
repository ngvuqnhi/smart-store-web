'use strict';
(async () => {
    const api = window.storeApi;
    const availabilityLabels = {
        IN_STOCK: 'Còn hàng',
        LOW_STOCK: 'Sắp hết hàng',
        OUT_OF_STOCK: 'Hết hàng',
        UNKNOWN: 'Chưa rõ tình trạng',
    };
    // Giá đến dưới dạng chuỗi thập phân ("27870000.00"); đổi sang xu (BigInt) để trừ không sai số.
    function toCents(value) {
        const match = value == null ? null : String(value).match(/^(-?\d+)(?:\.(\d{1,2}))?$/);
        return match ? BigInt(match[1]) * 100n + BigInt((match[2] || '0').padEnd(2, '0')) : null;
    }
    function fromCents(cents) {
        return String(cents / 100n) + '.' + String(cents % 100n).padStart(2, '0');
    }
    // So với lần ghi nhận trước đó (cũ hơn): giảm giá là tin tốt cho người mua nên tô xanh.
    function priceChange(current, previous) {
        const now = toCents(current);
        const before = toCents(previous);
        if (now == null || before == null) return {text: '—', className: ''};
        if (now === before) return {text: 'Không đổi', className: 'muted'};
        const diff = now > before ? now - before : before - now;
        return now > before
            ? {text: '▲ ' + api.money(fromCents(diff)), className: 'price-up'}
            : {text: '▼ ' + api.money(fromCents(diff)), className: 'price-down'};
    }
    function recordedTime(iso) {
        const date = new Date(iso);
        return (
            date.toLocaleTimeString('vi-VN', {hour: '2-digit', minute: '2-digit'}) +
            ' · ' +
            date.toLocaleDateString('vi-VN')
        );
    }
    function showPriceHistory(button, rows) {
        const host = document.getElementById('price-history');
        document
            .querySelectorAll('[data-price-history]')
            .forEach(other => other.setAttribute('aria-expanded', 'false'));
        button.setAttribute('aria-expanded', 'true');
        const header = api.element('div', undefined, 'price-history-head');
        const close = api.element('button', 'Đóng', 'button button-small');
        close.type = 'button';
        close.addEventListener('click', () => {
            host.hidden = true;
            button.setAttribute('aria-expanded', 'false');
            button.focus();
        });
        header.append(api.element('h3', 'Lịch sử giá · ' + (button.dataset.supplierName || 'Nhà cung cấp')), close);
        host.replaceChildren(header);
        if (!rows.length) {
            host.append(api.element('p', 'Chưa có lịch sử giá cho chào bán này.', 'muted'));
        } else {
            const table = api.element('table', undefined, 'price-history-table');
            const head = api.element('tr');
            for (const title of ['Thời điểm', 'Giá', 'Thay đổi', 'Tình trạng']) head.append(api.element('th', title));
            const body = api.element('tbody');
            // Server trả theo thời gian tăng dần; hiển thị mới nhất trước, so với lần ngay trước đó.
            rows.forEach((row, index) => {
                const change = priceChange(row.price, index > 0 ? rows[index - 1].price : undefined);
                const tr = api.element('tr');
                tr.append(
                    api.element('td', recordedTime(row.recordedAt)),
                    api.element('td', api.money(row.price)),
                    api.element('td', change.text, change.className),
                    api.element('td', availabilityLabels[row.availability] || row.availability),
                );
                body.prepend(tr);
            });
            table.append(api.element('thead'), body);
            table.tHead.append(head);
            host.append(table);
        }
        host.hidden = false;
        host.scrollIntoView?.({block: 'nearest', behavior: 'smooth'});
    }
    // Ô ngân sách: hiện số tiền dạng "30.000.000 ₫" và các nút chọn nhanh (data-budget="" là không giới hạn).
    function setupBudget(form) {
        const input = form.elements.maxBudget;
        const preview = document.getElementById('budget-preview');
        const chips = [...form.querySelectorAll('[data-budget]')];
        const sync = () => {
            const value = input.value.trim();
            if (preview) {
                preview.textContent = !value
                    ? 'Không giới hạn ngân sách'
                    : /^\d+$/.test(value)
                      ? api.money(value)
                      : 'Nhập số tiền bằng chữ số';
            }
            for (const chip of chips) chip.setAttribute('aria-pressed', String(chip.dataset.budget === value));
        };
        for (const chip of chips) {
            chip.addEventListener('click', () => {
                input.value = chip.dataset.budget;
                sync();
            });
        }
        input.addEventListener('input', sync);
        sync();
    }
    function renderResults(host, items) {
        host.replaceChildren(
            api.element('h2', items.length ? items.length + ' lựa chọn phù hợp' : 'Kết quả', 'results-title'),
        );
        if (!items.length) {
            host.append(
                api.element(
                    'p',
                    'Không có lựa chọn nào khớp điều kiện. Thử tăng ngân sách, chọn "Tất cả danh mục" hoặc bỏ yêu cầu RAM.',
                    'notice',
                ),
            );
            return;
        }
        // Lý do giống nhau ở mọi kết quả (bộ lọc hiện tại) thì chỉ ghi một lần dưới tiêu đề.
        const shared = items.every(item => item.reason === items[0].reason) ? items[0].reason : null;
        if (shared) host.append(api.element('p', shared, 'results-reason muted'));
        const grid = api.element('div', undefined, 'result-grid');
        items.forEach((item, index) => {
            const card = api.element('article', undefined, 'panel result-card');
            const title = api.element('h3');
            const link = api.element('a', item.productName || item.productId);
            link.href =
                '/products/' + encodeURIComponent(item.productId) + '?variantId=' + encodeURIComponent(item.variantId);
            title.append(link);
            const add = api.element('button', 'Thêm vào giỏ', 'button button-small');
            add.type = 'button';
            add.dataset.addCart = item.offerId;
            card.append(
                api.element('span', '#' + (index + 1), 'result-rank'),
                title,
                api.element('p', [item.variantName, item.supplierName].filter(Boolean).join(' · '), 'result-meta'),
                api.element('p', api.money(item.priceSnapshot), 'result-price'),
                ...(shared ? [] : [api.element('p', item.reason, 'result-reason')]),
                add,
            );
            grid.append(card);
        });
        host.append(grid);
        host.scrollIntoView?.({block: 'start', behavior: 'smooth'});
    }
    try {
        await api.ready;
        const form = document.getElementById('recommendation-form');
        if (form && api.isAdmin()) {
            for (const control of form.elements) control.disabled = true;
            // Đặt lời giải thích ngay trên form (hoặc cả khối bố cục) để thấy luôn, không phải cuộn.
            (form.closest('.recommendation-layout') || form).before(
                api.element(
                    'p',
                    'Tài khoản quản trị chỉ xem. Đăng nhập bằng tài khoản khách hàng để dùng đề xuất.',
                    'notice admin-notice',
                ),
            );
        }
        if (form) setupBudget(form);
        form?.addEventListener('submit', async event => {
            event.preventDefault();
            if (api.isAdmin()) return;
            const status = form.querySelector('.form-status');
            const button = form.querySelector('button[type=submit]');
            button.disabled = true;
            status.textContent = '';
            try {
                const data = new FormData(form);
                const preferences = {};
                if (data.get('ram')) preferences.ram = data.get('ram');
                const result = await api.request('/api/v1/recommendations', {
                    method: 'POST',
                    body: {
                        categoryId: data.get('categoryId') || null,
                        maxBudget: data.get('maxBudget') || null,
                        needsText: data.get('needsText') || null,
                        preferences,
                    },
                });
                renderResults(document.getElementById('recommendation-results'), result.items);
                status.textContent = api.state.user
                    ? 'Đã lưu yêu cầu và kết quả vào lịch sử tài khoản.'
                    : 'Đăng nhập để xem lại lịch sử đề xuất của tài khoản.';
                window.storeTrack?.('recommendation_view');
            } catch (error) {
                status.textContent = error.message;
            } finally {
                button.disabled = false;
            }
        });
        document.addEventListener('click', async event => {
            const button = event.target.closest('[data-price-history]');
            if (!button) return;
            try {
                const rows = await api.request('/api/v1/offers/' + button.dataset.priceHistory + '/history');
                showPriceHistory(button, rows);
            } catch (error) {
                window.storeToast?.(error.message);
            }
        });
    } catch (error) {
        window.storeToast?.(error.message);
    }
})();
