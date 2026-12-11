const {test} = require('node:test');
const assert = require('node:assert/strict');
const {load, json, until, settle} = require('./browser.cjs');

const html = `
    <button data-price-history="o1" data-supplier-name="Hoàng Hà Mobile" aria-expanded="false">Lịch sử giá</button>
    <div id="price-history" hidden></div>`;

function historyPage(rows) {
    const page = load({
        html,
        scripts: ['price-history.js'],
        route: r => (r.path === '/api/v1/offers/o1/history' ? json(200, rows) : undefined),
    });
    const host = () => page.document.getElementById('price-history');
    const table = () => [...host().querySelectorAll('tbody tr')].map(tr => [...tr.children].map(td => td.textContent));
    return {...page, host, table};
}

test('lịch sử giá có tên nhà bán, mới nhất ở trên, ghi rõ tăng giảm và tình trạng tiếng Việt', async () => {
    const page = historyPage([
        {recordedAt: '2026-10-30T03:00:00Z', price: '27870000.00', availability: 'IN_STOCK'},
        {recordedAt: '2026-10-31T03:00:00Z', price: '27870000.00', availability: 'LOW_STOCK'},
        {recordedAt: '2026-11-01T03:00:00Z', price: '27670000.00', availability: 'OUT_OF_STOCK'},
        {recordedAt: '2026-11-02T03:00:00Z', price: '27970000.50', availability: 'UNKNOWN'},
    ]);
    try {
        await page.window.storeApi.ready;
        page.document.querySelector('[data-price-history]').click();
        await until(() => !page.host().hidden);
        assert.equal(page.host().querySelector('h3').textContent, 'Lịch sử giá · Hoàng Hà Mobile');
        const rows = page.table();
        assert.deepEqual(
            rows.map(r => r.slice(1)),
            [
                ['27.970.000,5 ₫', '▲ 300.000,5 ₫', 'Chưa rõ tình trạng'],
                ['27.670.000 ₫', '▼ 200.000 ₫', 'Hết hàng'],
                ['27.870.000 ₫', 'Không đổi', 'Sắp hết hàng'],
                ['27.870.000 ₫', '—', 'Còn hàng'],
            ],
        );
        assert.match(rows[0][0], /^\d{2}:\d{2} · \d+\/\d+\/2026$/);
        assert.doesNotMatch(page.host().textContent, /IN_STOCK|OUT_OF_STOCK|LOW_STOCK|UNKNOWN/);
        assert.equal(page.document.querySelector('[data-price-history]').getAttribute('aria-expanded'), 'true');
    } finally {
        page.close();
    }
});

test('nút Đóng ẩn khung và trả trạng thái cho nút mở', async () => {
    const page = historyPage([{recordedAt: '2026-11-01T03:00:00Z', price: '1000.00', availability: 'IN_STOCK'}]);
    try {
        await page.window.storeApi.ready;
        const opener = page.document.querySelector('[data-price-history]');
        opener.click();
        await until(() => !page.host().hidden);
        [...page.host().querySelectorAll('button')].find(b => b.textContent === 'Đóng').click();
        assert.equal(page.host().hidden, true);
        assert.equal(opener.getAttribute('aria-expanded'), 'false');
    } finally {
        page.close();
    }
});

test('chưa có lịch sử thì báo rõ thay vì khung trống', async () => {
    const page = historyPage([]);
    try {
        await page.window.storeApi.ready;
        page.document.querySelector('[data-price-history]').click();
        await until(() => !page.host().hidden);
        assert.match(page.host().textContent, /Chưa có lịch sử giá cho chào bán này\./);
        assert.equal(page.host().querySelector('table'), null);
    } finally {
        page.close();
    }
});

test('biểu đồ giá: mỗi mốc một chấm, lần không mua được là chấm rỗng, rê chuột xem giá', async () => {
    const page = historyPage([
        {recordedAt: '2026-10-30T03:00:00Z', price: '27870000.00', availability: 'IN_STOCK'},
        {recordedAt: '2026-10-31T03:00:00Z', price: '27870000.00', availability: 'LOW_STOCK'},
        {recordedAt: '2026-11-01T03:00:00Z', price: '27670000.00', availability: 'OUT_OF_STOCK'},
        {recordedAt: '2026-11-02T03:00:00Z', price: '27970000.50', availability: 'UNKNOWN'},
    ]);
    try {
        await page.window.storeApi.ready;
        page.document.querySelector('[data-price-history]').click();
        await until(() => !page.host().hidden);
        const chart = page.host().querySelector('svg.price-chart');
        assert.ok(chart, 'có biểu đồ khi từ 2 mốc giá');
        assert.match(chart.getAttribute('aria-label'), /thấp nhất 27\.670\.000 ₫, cao nhất 27\.970\.000,5 ₫/);
        const dots = [...chart.querySelectorAll('.price-chart-dot')];
        assert.deepEqual(
            dots.map(dot => dot.classList.contains('is-out')),
            [false, false, true, true],
        );
        assert.match(chart.querySelector('.price-chart-line').getAttribute('d'), /^M[\d.]+ [\d.]+ H[\d.]+ V[\d.]+/);
        assert.match(
            chart.querySelector('.price-chart-point').getAttribute('aria-label'),
            /27\.870\.000 ₫ · Còn hàng$/,
        );
        assert.equal(chart.querySelector('title'), null, 'không dùng tooltip mặc định của trình duyệt');
        assert.match(page.host().textContent, /Chấm rỗng: lần ghi nhận hết hàng hoặc chưa rõ tình trạng\./);
        assert.ok(chart.compareDocumentPosition(page.host().querySelector('table')) & 4);
    } finally {
        page.close();
    }
});

test('biểu đồ động: chọn một chấm hiện ngày, giá, thay đổi; bấm để ghim, Esc để bỏ; dòng bảng được tô', async () => {
    const page = historyPage([
        {recordedAt: '2026-10-30T03:00:00Z', price: '27870000.00', availability: 'IN_STOCK'},
        {recordedAt: '2026-10-31T03:00:00Z', price: '27670000.00', availability: 'LOW_STOCK'},
        {recordedAt: '2026-11-01T03:00:00Z', price: '27970000.00', availability: 'OUT_OF_STOCK'},
    ]);
    try {
        await page.window.storeApi.ready;
        page.document.querySelector('[data-price-history]').click();
        await until(() => !page.host().hidden);
        const host = page.host();
        const tip = host.querySelector('.price-chart-tip');
        const cross = host.querySelector('.price-chart-cross');
        const points = [...host.querySelectorAll('.price-chart-point')];
        const activeRows = () => [...host.querySelectorAll('tbody tr.is-active')].map(tr => tr.children[1].textContent);
        assert.equal(tip.hidden, true);
        assert.equal(cross.style.display, 'none');
        assert.match(host.textContent, /Rê chuột hoặc bấm vào biểu đồ để xem ngày và giá/);

        points[1].dispatchEvent(new page.window.FocusEvent('focus'));
        assert.equal(tip.hidden, false);
        assert.match(tip.querySelector('.price-chart-tip-date').textContent, /^\d{2}:\d{2} · 31\/10\/2026$/);
        assert.equal(tip.querySelector('.price-chart-tip-price').textContent, '27.670.000 ₫');
        assert.equal(tip.querySelector('.price-chart-tip-meta').textContent, '▼ 200.000 ₫ · Sắp hết hàng');
        assert.ok(points[1].classList.contains('is-active'));
        assert.equal(cross.style.display, '');
        assert.equal(cross.getAttribute('x1'), points[1].querySelector('.price-chart-dot').getAttribute('cx'));
        assert.deepEqual(activeRows(), ['27.670.000 ₫']);

        points[2].querySelector('.price-chart-dot').dispatchEvent(new page.window.MouseEvent('click', {bubbles: true}));
        assert.ok(tip.classList.contains('is-pinned'));
        assert.equal(tip.querySelector('.price-chart-tip-meta').textContent, '▲ 300.000 ₫ · Hết hàng');
        host.querySelector('svg.price-chart').dispatchEvent(new page.window.Event('pointerleave'));
        assert.equal(tip.hidden, false, 'đã ghim thì rời chuột vẫn giữ khung');
        assert.deepEqual(activeRows(), ['27.970.000 ₫']);

        points[2].dispatchEvent(new page.window.KeyboardEvent('keydown', {key: 'Escape'}));
        assert.equal(tip.hidden, true);
        assert.deepEqual(activeRows(), []);
        points[0].dispatchEvent(new page.window.KeyboardEvent('keydown', {key: 'Enter'}));
        assert.ok(tip.classList.contains('is-pinned'));
        assert.equal(tip.querySelector('.price-chart-tip-meta').textContent, 'Lần đầu ghi nhận · Còn hàng');
    } finally {
        page.close();
    }
});

test('chỉ một mốc giá thì không vẽ biểu đồ, vẫn có bảng', async () => {
    const page = historyPage([{recordedAt: '2026-11-01T03:00:00Z', price: '1000.00', availability: 'IN_STOCK'}]);
    try {
        await page.window.storeApi.ready;
        page.document.querySelector('[data-price-history]').click();
        await until(() => !page.host().hidden);
        assert.equal(page.host().querySelector('svg'), null);
        assert.ok(page.host().querySelector('table'));
    } finally {
        page.close();
    }
});

test('bấm nhanh hai nhà bán: chỉ hiện lịch sử của lần bấm cuối dù phản hồi đầu về sau', async () => {
    const waiting = {};
    const page = load({
        html: `
            <button data-price-history="o1" data-supplier-name="Nhà bán A">A</button>
            <button data-price-history="o2" data-supplier-name="Nhà bán B">B</button>
            <div id="price-history" hidden></div>`,
        scripts: ['price-history.js'],
        route: r => {
            const id = r.path.match(/^\/api\/v1\/offers\/(o\d)\/history$/)?.[1];
            if (!id) return undefined;
            return new Promise(resolve => {
                waiting[id] = () =>
                    resolve(
                        json(200, [{recordedAt: '2026-11-01T03:00:00Z', price: '1000.00', availability: 'IN_STOCK'}]),
                    );
            });
        },
    });
    try {
        await page.window.storeApi.ready;
        const [a, b] = page.document.querySelectorAll('[data-price-history]');
        a.click();
        b.click();
        await until(() => waiting.o1 && waiting.o2);
        waiting.o2();
        const host = page.document.getElementById('price-history');
        await until(() => !host.hidden);
        waiting.o1();
        await settle();
        assert.equal(host.querySelector('h3').textContent, 'Lịch sử giá · Nhà bán B');
        assert.equal(a.getAttribute('aria-expanded'), 'false');
        assert.equal(b.getAttribute('aria-expanded'), 'true');
    } finally {
        page.close();
    }
});
