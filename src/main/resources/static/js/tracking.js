'use strict';
/* Ghi nhận hành vi ở phía trình duyệt cho bản trải nghiệm.
   Dữ liệu chỉ nằm trong localStorage, không có yêu cầu mạng nào.
   Xem docs/tracking-events.md cho danh sách sự kiện dự kiến gửi về DE. */
(() => {
    const storageKey = 'smart-store.events.v1';
    const optOutKey = 'smart-store.tracking.optout';
    const maxEvents = 200;
    const labels = {
        page_view: 'Lượt xem trang',
        product_view: 'Lượt xem sản phẩm',
        search: 'Lượt tìm kiếm',
        add_to_cart: 'Lượt thêm vào giỏ',
        recommendation_view: 'Lượt xem đề xuất',
        chatbot_open: 'Lượt mở trợ lý'
    };
    function optedOut() {
        try { return localStorage.getItem(optOutKey) === 'true'; } catch { return false; }
    }
    function readEvents() {
        try {
            const raw = JSON.parse(localStorage.getItem(storageKey) || '[]');
            if (!Array.isArray(raw)) return [];
            return raw.filter(e => e && typeof e.type === 'string' && typeof e.ts === 'number').slice(-maxEvents);
        } catch { return []; }
    }
    function writeEvents(events) {
        try { localStorage.setItem(storageKey, JSON.stringify(events.slice(-maxEvents))); return true; }
        catch { return false; }
    }
    /** Ghi một sự kiện. Các script khác gọi qua window.storeTrack. */
    function track(type, meta) {
        if (!labels[type] || optedOut()) return;
        const events = readEvents();
        events.push({type, path: location.pathname, ts: Date.now(), meta: meta || {}});
        writeEvents(events);
    }
    window.storeTrack = track;

    const main = document.getElementById('main-content');
    const params = new URLSearchParams(location.search);
    track('page_view', {title: document.title});
    if (main?.dataset.productId) {
        track('product_view', {
            id: main.dataset.productId, name: main.dataset.productName,
            icon: main.dataset.productIcon, price: main.dataset.productPrice, url: location.pathname
        });
    }
    if (params.get('q')) track('search', {query: params.get('q').slice(0, 100)});
    if (location.pathname.startsWith('/recommendations') && (params.get('submitted') === 'true' || location.pathname.endsWith('/results'))) {
        track('recommendation_view', {category: params.get('category') || '', budget: params.get('budget') || ''});
    }
    document.addEventListener('click', event => {
        const button = event.target.closest('[data-add-cart]');
        if (button && !button.disabled) track('add_to_cart', {offer: button.dataset.addCart});
    });

    // Trang cá nhân: hiển thị lại dữ liệu đã ghi nhận trên chính trình duyệt này.
    const summary = document.getElementById('tracking-summary');
    const optOutBox = document.getElementById('tracking-optout');
    const viewed = document.getElementById('recently-viewed');
    if (!summary && !viewed && !optOutBox) return;

    function element(tag, className, text) {
        const node = document.createElement(tag);
        if (className) node.className = className;
        if (text !== undefined) node.textContent = text;
        return node;
    }
    function renderSummary() {
        if (!summary) return;
        const events = readEvents();
        const counts = new Map();
        for (const event of events) counts.set(event.type, (counts.get(event.type) || 0) + 1);
        summary.replaceChildren();
        if (counts.size === 0) {
            summary.append(element('li', 'muted', optedOut() ? 'Đang tạm dừng ghi nhận.' : 'Chưa có hoạt động nào.'));
            return;
        }
        for (const [type, count] of [...counts].sort((a, b) => b[1] - a[1])) {
            const row = element('li');
            row.append(element('span', '', labels[type]), element('strong', '', String(count)));
            summary.append(row);
        }
    }
    function renderViewed() {
        if (!viewed) return;
        const seen = new Map();
        for (const event of readEvents()) {
            if (event.type === 'product_view' && event.meta?.id) seen.set(event.meta.id, event.meta);
        }
        const items = [...seen.values()].reverse().slice(0, 4);
        viewed.replaceChildren();
        for (const item of items) {
            const card = element('article', 'panel viewed-card');
            const heading = element('h3');
            const link = element('a', '', item.name || item.id);
            link.href = item.url || ('/products/' + item.id);
            heading.append(link);
            card.append(heading, element('p', 'price', item.price || ''));
            viewed.append(card);
        }
        const empty = document.getElementById('recently-viewed-empty');
        if (empty) empty.hidden = items.length > 0;
        viewed.hidden = items.length === 0;
    }
    if (optOutBox) {
        optOutBox.checked = optedOut();
        optOutBox.addEventListener('change', () => {
            try { localStorage.setItem(optOutKey, String(optOutBox.checked)); } catch { /* trình duyệt chặn lưu */ }
            window.storeToast?.(optOutBox.checked ? 'Đã tạm dừng ghi nhận hành vi.' : 'Đã bật lại ghi nhận hành vi.');
            renderSummary();
        });
    }
    document.getElementById('tracking-clear')?.addEventListener('click', () => {
        try { localStorage.removeItem(storageKey); } catch { /* trình duyệt chặn lưu */ }
        renderSummary(); renderViewed();
        window.storeToast?.('Đã xóa dữ liệu hoạt động trên trình duyệt này.');
    });
    renderSummary(); renderViewed();
})();
