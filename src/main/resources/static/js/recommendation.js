'use strict';
(async () => {
    const api = window.storeApi;
    const availabilityLabels = {
        IN_STOCK: 'Còn hàng',
        LOW_STOCK: 'Sắp hết hàng',
        OUT_OF_STOCK: 'Hết hàng',
        PRE_ORDER: 'Đặt trước',
        UNKNOWN: 'Chưa rõ tình trạng',
    };
    // Giá đến dưới dạng chuỗi thập phân ("27870000.00"); đổi sang xu (BigInt) để trừ không sai số.
    function toCents(value) {
        const match = value == null ? null : String(value).match(/^(-?\d+)(?:\.(\d+))?$/);
        return match ? BigInt(match[1]) * 100n + BigInt((match[2] || '0').slice(0, 2).padEnd(2, '0')) : null;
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
    const SVG_NS = 'http://www.w3.org/2000/svg';
    function svg(tag, attributes, parent) {
        const node = document.createElementNS(SVG_NS, tag);
        for (const [name, value] of Object.entries(attributes)) node.setAttribute(name, String(value));
        parent?.append(node);
        return node;
    }
    // Nhãn trục giá ngắn gọn: "27,9 tr" cho hàng triệu, "289 k" cho hàng nghìn.
    function shortMoney(value, largest) {
        return largest >= 1e6
            ? (value / 1e6).toLocaleString('vi-VN', {maximumFractionDigits: 1}) + ' tr'
            : Math.round(value / 1e3).toLocaleString('vi-VN') + ' k';
    }
    /**
     * Biểu đồ giá theo thời gian của một chào bán, đặt trên bảng mốc giá (bảng vẫn giữ để đọc số chính xác). Đường bậc
     * thang vì giá giữ nguyên giữa hai lần ghi nhận; chấm rỗng là lần ghi nhận không mua được (hết hàng, chưa rõ). Rê chuột
     * hoặc dùng phím Tab lên từng chấm để xem thời điểm, giá và tình trạng. Cần từ 2 mốc có giá.
     */
    function priceChart(rows, availableWidth) {
        const points = rows
            .filter(row => row.price != null)
            .map(row => ({time: new Date(row.recordedAt).getTime(), price: Number(row.price), row}));
        if (points.length < 2) return null;
        // Vẽ theo bề rộng thật của khung (1 đơn vị = 1px) để chữ trục giữ đúng cỡ; không đo được thì 640.
        const width = availableWidth >= 320 ? Math.round(availableWidth) : 640;
        const height = 210;
        const left = 64;
        const right = 18;
        const top = 14;
        const bottom = 30;
        const prices = points.map(p => p.price);
        const times = points.map(p => p.time);
        const lowest = Math.min(...prices);
        const highest = Math.max(...prices);
        const pad = (highest - lowest) * 0.15 || highest * 0.05 || 1;
        const [floor, ceiling] = [lowest - pad, highest + pad];
        const [first, last] = [Math.min(...times), Math.max(...times)];
        const x = (point, index) =>
            left +
            (last === first ? index / (points.length - 1) : (point.time - first) / (last - first)) *
                (width - left - right);
        const y = price => top + ((ceiling - price) / (ceiling - floor)) * (height - top - bottom);
        const chart = svg('svg', {
            viewBox: '0 0 ' + width + ' ' + height,
            class: 'price-chart',
            role: 'img',
            'aria-label':
                'Biểu đồ giá từ ' +
                new Date(first).toLocaleDateString('vi-VN') +
                ' đến ' +
                new Date(last).toLocaleDateString('vi-VN') +
                ': thấp nhất ' +
                api.money(String(lowest)) +
                ', cao nhất ' +
                api.money(String(highest)),
        });
        const axis = svg('g', {class: 'price-chart-axis'}, chart);
        for (const value of lowest === highest ? [lowest] : [highest, (lowest + highest) / 2, lowest]) {
            svg('line', {x1: left, x2: width - right, y1: y(value), y2: y(value), class: 'price-chart-grid'}, axis);
            svg('text', {x: left - 8, y: y(value) + 4, 'text-anchor': 'end'}, axis).textContent = shortMoney(
                value,
                highest,
            );
        }
        const dateLabel = time => {
            const date = new Date(time);
            return String(date.getDate()).padStart(2, '0') + '/' + String(date.getMonth() + 1).padStart(2, '0');
        };
        svg('text', {x: left, y: height - 8, 'text-anchor': 'start'}, axis).textContent = dateLabel(first);
        svg('text', {x: width - right, y: height - 8, 'text-anchor': 'end'}, axis).textContent = dateLabel(last);
        let path = '';
        points.forEach((point, index) => {
            path += index
                ? ' H' + x(point, index) + ' V' + y(point.price)
                : 'M' + x(point, index) + ' ' + y(point.price);
        });
        svg('path', {d: path, class: 'price-chart-line'}, chart);
        points.forEach((point, index) => {
            const buyable = ['IN_STOCK', 'LOW_STOCK'].includes(point.row.availability);
            const group = svg('g', {class: 'price-chart-point', tabindex: 0}, chart);
            svg('circle', {cx: x(point, index), cy: y(point.price), r: 11, class: 'price-chart-hit'}, group);
            svg(
                'circle',
                {
                    cx: x(point, index),
                    cy: y(point.price),
                    r: 4.5,
                    class: 'price-chart-dot' + (buyable ? '' : ' is-out'),
                },
                group,
            );
            svg('title', {}, group).textContent =
                recordedTime(point.row.recordedAt) +
                ': ' +
                api.money(point.row.price) +
                ' · ' +
                (availabilityLabels[point.row.availability] || point.row.availability);
        });
        return chart;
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
            // Khung đang ẩn nên đo theo khối cha, trừ phần đệm hai bên của khung lịch sử giá.
            const chart = priceChart(rows, (host.parentElement?.clientWidth || 0) - 44);
            if (chart) {
                host.append(chart);
                if (rows.some(row => !['IN_STOCK', 'LOW_STOCK'].includes(row.availability))) {
                    host.append(
                        api.element(
                            'p',
                            'Chấm rỗng: lần ghi nhận hết hàng hoặc chưa rõ tình trạng.',
                            'muted chart-note',
                        ),
                    );
                }
            }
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
            link.href = '/products/' + encodeURIComponent(item.productId);
            title.append(link);
            const add = api.element('button', 'Thêm vào giỏ', 'button button-small');
            add.type = 'button';
            add.dataset.addCart = item.offerId;
            card.append(
                api.element('span', '#' + (index + 1), 'result-rank'),
                title,
                api.element('p', item.supplierName, 'result-meta'),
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
