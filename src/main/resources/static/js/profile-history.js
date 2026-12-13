'use strict';
// Trang cá nhân: lịch sử hoạt động và các hội thoại đã lưu, tải theo trang.
(async () => {
    const api = window.storeApi;
    const internalPath = path => (typeof path === 'string' && /^\/(?!\/)/.test(path) ? path : null);
    /** Không liệt kê lượt mở chính trang cá nhân và các trang đổi thông tin tài khoản. */
    const ACCOUNT_PAGE = /^\/(profile|onboarding)(\/|$)/;

    /** Câu tiếng Việt cho một sự kiện hành vi, kèm link nếu có trang để mở lại. */
    function describeEvent(event) {
        const product = event.productName || 'một sản phẩm';
        const productLink = event.productId ? api.productUrl(event.productId) : null;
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
            case 'chatbot_open':
                return {text: 'Mở trợ lý mua sắm', href: null};
            case 'page_view': {
                const title = String(event.payload?.title || '').split(' | ')[0];
                return {text: 'Xem trang ' + (title || event.path || ''), href: internalPath(event.path)};
            }
            default:
                return {text: 'Hoạt động khác', href: null};
        }
    }
    /** Lượt xem trang đi kèm một sự kiện khác cùng trang, cùng lúc (ví dụ xem sản phẩm) thì bỏ cho đỡ trùng. */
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

    /**
     * Danh sách tải theo trang: trang đầu ngay, các trang sau khi bấm "Xem thêm". render trả về số dòng đã hiện;
     * trang đầu toàn dòng bị lọc bỏ thì tự tải tiếp (tối đa 5 trang) trước khi báo trống.
     */
    async function pagedList(host, {path, size, render, empty}) {
        let page = 0;
        let shown = 0;
        const more = api.element('button', 'Xem thêm', 'button button-small history-more');
        more.type = 'button';
        more.hidden = true;
        host.after(more);
        async function next() {
            more.disabled = true;
            try {
                let rows;
                do {
                    rows = await api.request(path + '?page=' + page + '&size=' + size);
                    page += 1;
                    shown += render(rows);
                } while (!shown && rows.length === size && page < 5);
                more.hidden = rows.length < size;
                if (!shown && more.hidden) empty();
            } finally {
                more.disabled = false;
            }
        }
        more.addEventListener('click', () =>
            next()
                .then(() => more.hidden || more.focus())
                .catch(error => window.storeToast?.(error.message)),
        );
        await next();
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
    function activityItem(event) {
        const {text, href} = describeEvent(event);
        const item = api.element('li', undefined, 'activity-item');
        const label = api.element(href ? 'a' : 'span', text);
        if (href) label.href = href;
        item.append(label, api.element('span', api.dateTime(event.occurredAt), 'muted activity-time'));
        return item;
    }

    /** Hội thoại đã lưu: mở ở trang Trợ lý AI, tiếp tục hỏi trong cùng hội thoại. */
    function conversationItem(conversation) {
        const item = api.element('div', undefined, 'history-item');
        const link = api.element('a', undefined, 'history-toggle');
        link.href = '/assistant?c=' + encodeURIComponent(conversation.id);
        const text = api.element('span');
        text.append(
            api.element('span', conversation.title || 'Hội thoại', 'history-title'),
            api.element('span', 'Cập nhật ' + api.dateTime(conversation.updated_at), 'history-meta'),
        );
        link.append(text, api.element('span', 'Mở trong trợ lý', 'history-action'));
        item.append(link);
        return item;
    }

    async function showActivity(host) {
        const loaded = [];
        await pagedList(host, {
            path: '/api/v1/me/events',
            size: 30,
            render: events => {
                loaded.push(...events);
                const shown = events.filter(
                    event =>
                        !duplicatePageView(event, loaded) &&
                        !(event.type === 'page_view' && ACCOUNT_PAGE.test(event.path)),
                );
                for (const event of shown) host.append(activityItem(event));
                return shown.length;
            },
            empty: () => host.append(api.element('li', 'Chưa có hoạt động.')),
        });
    }
    async function showConversations(host) {
        await pagedList(host, {
            path: '/api/v1/conversations',
            size: 10,
            render: conversations => {
                for (const conversation of conversations) host.append(conversationItem(conversation));
                return conversations.length;
            },
            empty: () => host.append(emptyState('Chưa có hội thoại nào. ', 'Hỏi trợ lý AI', '/assistant')),
        });
    }

    try {
        await api.ready;
        const activity = document.getElementById('activity-list');
        if (!activity || !api.state.user || api.isAdmin()) return;
        await showActivity(activity);
        await showConversations(document.getElementById('conversation-history'));
    } catch (error) {
        window.storeToast?.(error.message);
    }
})();
