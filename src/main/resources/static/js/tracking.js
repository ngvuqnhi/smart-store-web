'use strict';
// Ghi nhận hành vi (xem trang, tìm kiếm, bấm sang nhà bán): xếp hàng đợi và gửi lên server.
(async () => {
    const api = window.storeApi;
    const storageKey = 'smart-store.pending-events.v2';
    const allowed = new Set(['page_view', 'product_view', 'search', 'add_to_cart', 'chatbot_open', 'outbound_click']);
    try {
        await api.ready;
        if (api.isAdmin()) {
            try {
                sessionStorage.removeItem(storageKey);
            } catch {}
            return;
        }
        const owner = api.state.user?.id || 'guest';
        let queue = [];
        try {
            const stored = JSON.parse(sessionStorage.getItem(storageKey) || '[]');
            queue = Array.isArray(stored) ? stored.filter(x => x.owner === owner).slice(-200) : [];
        } catch {}
        function save() {
            try {
                sessionStorage.setItem(storageKey, JSON.stringify(queue));
            } catch {}
        }
        function remove(ids) {
            queue = queue.filter(e => !ids.has(e.id));
            save();
        }
        async function send(events) {
            const result = await api.request('/api/v1/events', {
                method: 'POST',
                body: {events: events.map(({owner: _owner, ...event}) => event)},
                keepalive: true,
            });
            return new Set(result.acceptedIds);
        }
        function rejected(error) {
            return error.status >= 400 && error.status < 500 && ![401, 403, 408, 429].includes(error.status);
        }
        async function sendQueued() {
            const batch = queue.slice(0, 50);
            try {
                remove(await send(batch));
            } catch (error) {
                if (!rejected(error)) return;
                for (const event of batch) {
                    try {
                        remove(await send([event]));
                    } catch (single) {
                        if (!rejected(single)) return;
                        remove(new Set([event.id]));
                    }
                }
            }
        }
        let inFlight = null;
        function flush() {
            if (inFlight || !queue.length || api.state.user?.trackingOptOut) return inFlight;
            inFlight = sendQueued().finally(() => {
                inFlight = null;
            });
            return inFlight;
        }
        // Trang so sánh chỉ có nghĩa khi kèm danh sách sản phẩm: giữ ?ids= để lịch sử mở lại đúng bảng.
        function trackedPath() {
            const ids = new URLSearchParams(location.search).get('ids');
            if (location.pathname === '/compare' && ids) {
                return ('/compare?ids=' + ids.replace(/[^0-9,]/g, '')).slice(0, 500);
            }
            return location.pathname;
        }
        window.storeTrack = (type, meta = {}) => {
            if (!allowed.has(type) || api.state.user?.trackingOptOut) return;
            const event = {
                owner,
                id: crypto.randomUUID(),
                type,
                path: trackedPath(),
                occurredAt: new Date().toISOString(),
                payload: {},
            };
            if (type === 'product_view') event.productId = meta.id;
            if (['add_to_cart', 'outbound_click'].includes(type)) event.offerId = meta.offer;
            if (type === 'search') event.payload.query = String(meta.query || '').slice(0, 100);
            if (type === 'page_view') event.payload.title = document.title.slice(0, 200);
            queue.push(event);
            queue = queue.slice(-200);
            save();
            flush();
        };
        window.storeTrack('page_view');
        const main = document.getElementById('main-content');
        if (main?.dataset.productId) window.storeTrack('product_view', {id: main.dataset.productId});
        const query = new URLSearchParams(location.search).get('q');
        if (query) window.storeTrack('search', {query});
        document.addEventListener('click', event => {
            const outbound = event.target.closest('[data-outbound-offer]');
            if (outbound) window.storeTrack('outbound_click', {offer: outbound.dataset.outboundOffer});
        });
        setInterval(flush, 10000);
        document.addEventListener('visibilitychange', () => {
            if (document.hidden) flush();
        });
        if (api.state.user?.trackingOptOut) {
            queue = [];
            save();
        }
    } catch (error) {
        window.storeToast?.(error.message);
    }
})();
