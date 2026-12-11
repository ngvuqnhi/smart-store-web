'use strict';
// Lịch sử giá của một chào bán trên trang chi tiết: biểu đồ và bảng các lần ghi nhận.
(() => {
    const api = window.storeApi;
    function toCents(value) {
        const match = value == null ? null : String(value).match(/^(-?\d+)(?:\.(\d+))?$/);
        return match ? BigInt(match[1]) * 100n + BigInt((match[2] || '0').slice(0, 2).padEnd(2, '0')) : null;
    }
    function fromCents(cents) {
        return String(cents / 100n) + '.' + String(cents % 100n).padStart(2, '0');
    }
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
    const SVG_NS = 'http://www.w3.org/2000/svg';
    function svg(tag, attributes, parent) {
        const node = document.createElementNS(SVG_NS, tag);
        for (const [name, value] of Object.entries(attributes)) node.setAttribute(name, String(value));
        parent?.append(node);
        return node;
    }
    function shortMoney(value, largest) {
        return largest >= 1e6
            ? (value / 1e6).toLocaleString('vi-VN', {maximumFractionDigits: 1}) + ' tr'
            : Math.round(value / 1e3).toLocaleString('vi-VN') + ' k';
    }

    function dateLabel(time) {
        const date = new Date(time);
        return String(date.getDate()).padStart(2, '0') + '/' + String(date.getMonth() + 1).padStart(2, '0');
    }
    function stockText(row) {
        return api.availability(row.availability) || row.availability;
    }

    /**
     * Biểu đồ giá dạng bậc thang. Rê chuột: đường dóng dọc bám mốc gần nhất và khung hiện ngày giờ, giá, thay đổi,
     * tình trạng. Bấm (hoặc chạm) vào biểu đồ để ghim khung ở mốc đó, bấm lại để bỏ ghim. Bàn phím: Tab tới một chấm,
     * mũi tên trái/phải chuyển mốc, Enter ghim, Esc bỏ ghim. {@code onActive(row|null)} báo mốc đang xem để tô dòng bảng.
     */
    function priceChart(rows, availableWidth, onActive = () => {}) {
        const points = rows
            .map((row, index) => ({row, index}))
            .filter(({row}) => row.price != null)
            .map(({row, index}) => ({
                time: new Date(row.recordedAt).getTime(),
                price: Number(row.price),
                row,
                previous: index > 0 ? rows[index - 1] : undefined,
            }));
        if (points.length < 2) return null;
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
        const wrap = api.element('div', undefined, 'price-chart-wrap');
        const chart = svg(
            'svg',
            {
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
            },
            wrap,
        );
        const axis = svg('g', {class: 'price-chart-axis'}, chart);
        for (const value of lowest === highest ? [lowest] : [highest, (lowest + highest) / 2, lowest]) {
            svg('line', {x1: left, x2: width - right, y1: y(value), y2: y(value), class: 'price-chart-grid'}, axis);
            svg('text', {x: left - 8, y: y(value) + 4, 'text-anchor': 'end'}, axis).textContent = shortMoney(
                value,
                highest,
            );
        }
        svg('text', {x: left, y: height - 8, 'text-anchor': 'start'}, axis).textContent = dateLabel(first);
        svg('text', {x: width - right, y: height - 8, 'text-anchor': 'end'}, axis).textContent = dateLabel(last);
        const cross = svg('line', {x1: 0, x2: 0, y1: top, y2: height - bottom, class: 'price-chart-cross'}, chart);
        cross.style.display = 'none';
        let path = '';
        points.forEach((point, index) => {
            path += index
                ? ' H' + x(point, index) + ' V' + y(point.price)
                : 'M' + x(point, index) + ' ' + y(point.price);
        });
        svg('path', {d: path, class: 'price-chart-line'}, chart);

        const tip = api.element('div', undefined, 'price-chart-tip');
        tip.hidden = true;
        tip.setAttribute('role', 'status');
        tip.setAttribute('aria-live', 'polite');
        wrap.append(tip);

        const groups = points.map((point, index) => {
            const buyable = ['IN_STOCK', 'LOW_STOCK'].includes(point.row.availability);
            const group = svg('g', {class: 'price-chart-point', tabindex: 0}, chart);
            svg('circle', {cx: x(point, index), cy: y(point.price), r: 12, class: 'price-chart-hit'}, group);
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
            group.setAttribute(
                'aria-label',
                api.dateTime(point.row.recordedAt) + ': ' + api.money(point.row.price) + ' · ' + stockText(point.row),
            );
            return group;
        });

        let active = -1;
        let pinned = -1;
        // Toạ độ trong viewBox ↔ pixel trên màn hình (SVG co giãn theo bề rộng khung).
        const scale = () => {
            const box = chart.getBoundingClientRect();
            return box.width ? box.width / width : 1;
        };
        function fillTip(point) {
            const change = point.previous
                ? priceChange(point.row.price, point.previous.price)
                : {text: 'Lần đầu ghi nhận', className: ''};
            const meta = api.element('span', undefined, 'price-chart-tip-meta');
            meta.append(api.element('span', change.text, change.className), ' · ' + stockText(point.row));
            tip.replaceChildren(
                api.element('span', api.dateTime(point.row.recordedAt), 'price-chart-tip-date'),
                api.element('strong', api.money(point.row.price), 'price-chart-tip-price'),
                meta,
            );
        }
        function placeTip(index) {
            const ratio = scale();
            const px = x(points[index], index) * ratio;
            const py = y(points[index].price) * ratio;
            const half = tip.offsetWidth / 2;
            const room = wrap.clientWidth || width * ratio;
            tip.style.left = Math.min(Math.max(px, half), Math.max(half, room - half)) + 'px';
            tip.style.top = py + 'px';
            tip.classList.toggle('is-below', py < tip.offsetHeight + 16);
        }
        function show(index) {
            if (index < 0) return hide();
            active = index;
            groups.forEach((group, i) => group.classList.toggle('is-active', i === index));
            const at = x(points[index], index);
            cross.setAttribute('x1', at);
            cross.setAttribute('x2', at);
            cross.style.display = '';
            fillTip(points[index]);
            tip.classList.toggle('is-pinned', index === pinned);
            tip.hidden = false;
            placeTip(index);
            onActive(points[index].row);
        }
        function hide() {
            active = -1;
            groups.forEach(group => group.classList.remove('is-active'));
            cross.style.display = 'none';
            tip.hidden = true;
            onActive(null);
        }
        const settle = () => (pinned >= 0 ? show(pinned) : hide());
        function nearest(clientX) {
            const at = (clientX - chart.getBoundingClientRect().left) / scale();
            let best = 0;
            points.forEach((point, index) => {
                if (Math.abs(x(point, index) - at) < Math.abs(x(points[best], best) - at)) best = index;
            });
            return best;
        }
        function togglePin(index) {
            pinned = pinned === index ? -1 : index;
            show(index);
        }
        chart.addEventListener('pointermove', event => {
            const index = nearest(event.clientX);
            if (index !== active) show(index);
        });
        chart.addEventListener('pointerleave', settle);
        chart.addEventListener('click', event => {
            const group = event.target.closest?.('.price-chart-point');
            togglePin(group ? groups.indexOf(group) : nearest(event.clientX));
        });
        groups.forEach((group, index) => {
            group.addEventListener('focus', () => show(index));
            group.addEventListener('blur', () => setTimeout(() => wrap.contains(document.activeElement) || settle()));
            group.addEventListener('keydown', event => {
                const step = {ArrowLeft: -1, ArrowRight: 1}[event.key];
                if (step) {
                    event.preventDefault();
                    groups[Math.min(Math.max(index + step, 0), groups.length - 1)].focus();
                } else if (event.key === 'Enter' || event.key === ' ') {
                    event.preventDefault();
                    togglePin(index);
                } else if (event.key === 'Escape') {
                    pinned = -1;
                    hide();
                }
            });
        });
        return wrap;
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
            const lines = new Map();
            rows.forEach((row, index) => {
                const change = priceChange(row.price, index > 0 ? rows[index - 1].price : undefined);
                const tr = api.element('tr');
                tr.append(
                    api.element('td', api.dateTime(row.recordedAt)),
                    api.element('td', api.money(row.price)),
                    api.element('td', change.text, change.className),
                    api.element('td', api.availability(row.availability) || row.availability),
                );
                lines.set(row, tr);
                body.prepend(tr);
            });
            table.append(api.element('thead'), body);
            table.tHead.append(head);
            const chart = priceChart(rows, (host.parentElement?.clientWidth || 0) - 44, row => {
                for (const [key, tr] of lines) tr.classList.toggle('is-active', key === row);
            });
            if (chart) {
                host.append(
                    chart,
                    api.element(
                        'p',
                        'Rê chuột hoặc bấm vào biểu đồ để xem ngày và giá từng lần ghi nhận.',
                        'muted chart-note',
                    ),
                );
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
    // Bấm nhanh nhiều nhà bán: chỉ hiện phản hồi của lần bấm cuối.
    let historyTicket = 0;
    document.addEventListener('click', async event => {
        const button = event.target.closest('[data-price-history]');
        if (!button) return;
        const ticket = ++historyTicket;
        try {
            const rows = await api.request('/api/v1/offers/' + button.dataset.priceHistory + '/history');
            if (ticket === historyTicket) showPriceHistory(button, rows);
        } catch (error) {
            if (ticket === historyTicket) window.storeToast?.(error.message);
        }
    });
})();
