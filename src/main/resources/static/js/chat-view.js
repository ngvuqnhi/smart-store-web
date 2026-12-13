'use strict';
// Phần dùng chung của trợ lý (khung chat góc màn hình và trang /assistant): vẽ tin nhắn, bảng sản phẩm AI gợi ý,
// và ghi nhớ câu hỏi đang chờ trả lời giữa các trang (sessionStorage của tab).
(() => {
    const api = window.storeApi;
    // Câu trả lời AI có xuống dòng, **in đậm** và *in nghiêng*; dựng bằng DOM để không chèn HTML lạ. Dấu * đứng một
    // mình (phép nhân, ghi chú) giữ nguyên vì không có cặp đóng mở ngay sát chữ.
    function richText(text) {
        const box = api.element('div', undefined, 'chatbot-text');
        for (const part of String(text ?? '').split(/(\*\*[^*\n]+\*\*|\*[^*\s][^*\n]*?[^*\s]\*|\*[^*\s]\*)/)) {
            if (/^\*\*[^*\n]+\*\*$/.test(part)) box.append(api.element('strong', part.slice(2, -2)));
            else if (/^\*[^*\n]+\*$/.test(part)) box.append(api.element('em', part.slice(1, -1)));
            else if (part) box.append(document.createTextNode(part));
        }
        return box;
    }
    // Nút Lưu (yêu thích) và Thêm vào giỏ dùng chung bộ xử lý data-favorite, data-add-cart của favorites.js, cart.js.
    function productActions(product) {
        if (!product.productId && !product.offerId) return null;
        const actions = api.element('div', undefined, 'chatbot-actions');
        if (product.productId) {
            const save = api.element('button', undefined, 'button button-small favorite-button');
            save.type = 'button';
            save.dataset.favorite = product.productId;
            save.setAttribute('aria-pressed', 'false');
            save.setAttribute('aria-label', 'Lưu ' + (product.name || 'sản phẩm') + ' vào Yêu thích');
            save.append(api.icon('heart'), api.element('span', 'Lưu', undefined));
            actions.append(save);
        }
        if (product.offerId) {
            const add = api.element('button', undefined, 'button button-small button-primary');
            add.type = 'button';
            add.dataset.addCart = product.offerId;
            add.setAttribute('aria-label', 'Thêm ' + (product.name || 'sản phẩm') + ' vào giỏ');
            add.append(api.icon('cart'), api.element('span', 'Thêm vào giỏ'));
            actions.append(add);
        }
        return actions;
    }
    // Sản phẩm AI gợi ý dạng bảng: mỗi máy một dòng (tên, giá, cấu hình), dòng phụ ghi lý do và lưu ý.
    function suggestionTable(products) {
        const wrap = api.element('div', undefined, 'chatbot-table-wrap');
        const table = api.element('table', undefined, 'chatbot-table');
        table.append(api.element('caption', 'Sản phẩm gợi ý (' + products.length + ')'));
        const head = api.element('tr');
        for (const label of ['Sản phẩm', 'Giá', 'Cấu hình']) {
            const th = api.element('th', label);
            th.scope = 'col';
            head.append(th);
        }
        const thead = api.element('thead');
        thead.append(head);
        const body = api.element('tbody');
        products.forEach((product, index) => {
            const row = api.element('tr', undefined, 'chatbot-row');
            const name = api.element('th', undefined, 'chatbot-cell-name');
            name.scope = 'row';
            // Sản phẩm đã khớp catalog thì mở trang sản phẩm; chưa khớp thì tìm theo tên.
            const link = api.element('a', product.name || 'Sản phẩm', 'chatbot-product-name');
            if (product.productId) {
                link.href = api.productUrl(product.productId);
            } else {
                link.href = '/products?q=' + encodeURIComponent(product.name || '');
                link.title = 'Tìm trên cửa hàng: ' + (product.name || '');
            }
            const label = api.element('div', undefined, 'chatbot-name');
            label.append(link);
            if (product.brand) label.append(api.element('small', product.brand, 'muted'));
            const nameCell = api.element('div', undefined, 'chatbot-name-cell');
            nameCell.append(api.element('span', String(index + 1), 'chatbot-rank'), label);
            name.append(nameCell);
            const price = api.element('td', undefined, 'chatbot-cell-price');
            price.append(api.element('strong', product.price != null ? api.money(product.price) : 'Chưa có giá'));
            const stock = api.availability(product.availability);
            if (stock) price.append(api.element('small', stock, 'muted'));
            const specs = api.element('td', undefined, 'chatbot-cell-specs');
            if (product.specs?.length) for (const spec of product.specs) specs.append(api.element('span', spec));
            else specs.append(api.element('span', '—', 'muted'));
            row.append(name, price, specs);
            body.append(row);
            const actions = productActions(product);
            if (product.reason || product.limitations?.length || actions) {
                const noteRow = api.element('tr', undefined, 'chatbot-row-note');
                const cell = api.element('td');
                cell.colSpan = 3;
                if (product.reason) cell.append(api.element('p', 'Vì sao: ' + product.reason));
                if (product.limitations?.length) {
                    cell.append(api.element('p', 'Lưu ý: ' + product.limitations.join('; '), 'chatbot-product-limit'));
                }
                if (actions) cell.append(actions);
                noteRow.append(cell);
                body.append(noteRow);
            }
        });
        table.append(thead, body);
        wrap.append(table);
        return wrap;
    }
    function detailsBlock(details) {
        const nodes = [];
        if (details.steps?.length) {
            const steps = api.element('details', undefined, 'chatbot-steps');
            steps.append(api.element('summary', 'Các bước đã thực hiện (' + details.steps.length + ')'));
            const list = api.element('ol');
            for (const step of details.steps) list.append(api.element('li', step));
            steps.append(list);
            nodes.push(steps);
        }
        if (details.products?.length) nodes.push(suggestionTable(details.products));
        return nodes;
    }
    function messageRow(message) {
        const mine = message.sender === 'USER';
        const row = api.element('div', undefined, 'chatbot-message' + (mine ? ' is-mine' : ''));
        row.append(api.element('strong', mine ? 'Bạn' : 'Trợ lý', 'chatbot-sender'), richText(message.content));
        for (const product of message.products || []) {
            const link = api.element('a', product.name);
            link.href = api.productUrl(product.id);
            row.append(api.element('br'), link);
        }
        if (!mine && message.details) row.append(...detailsBlock(message.details));
        return row;
    }

    // Câu hỏi đang chờ AI trả lời (khoảng nửa phút mỗi lượt): {conversation, started}. Server vẫn xử lý và lưu câu
    // trả lời dù trình duyệt đã chuyển trang, nên trang sau đọc lại mục này để tiếp tục chờ.
    const PENDING_KEY = 'smart-store-chat-pending';
    const PENDING_LIMIT = 5 * 60 * 1000;
    function loadPending() {
        let saved = null;
        try {
            saved = JSON.parse(sessionStorage.getItem(PENDING_KEY) || 'null');
        } catch {
            saved = null;
        }
        if (saved?.conversation && Date.now() - saved.started < PENDING_LIMIT) return saved;
        if (saved) clearPending();
        return null;
    }
    function savePending(pending) {
        try {
            sessionStorage.setItem(PENDING_KEY, JSON.stringify(pending));
        } catch {
            // Trình duyệt chặn sessionStorage: vẫn chờ được trong trang hiện tại.
        }
    }
    function clearPending() {
        try {
            sessionStorage.removeItem(PENDING_KEY);
        } catch {
            // Không có sessionStorage thì không có gì để xoá.
        }
    }
    /** Tin cuối là câu hỏi gửi chưa quá PENDING_LIMIT: trợ lý có thể vẫn đang trả lời. */
    function waitingSince(messages) {
        const last = messages.at(-1);
        const sentAt = last?.createdAt ? new Date(last.createdAt).getTime() : NaN;
        return last?.sender === 'USER' && Date.now() - sentAt < PENDING_LIMIT ? sentAt : null;
    }

    window.storeChat = {
        messageRow,
        PENDING_LIMIT,
        pollMs: () => window.storeChatPollMs || 4000,
        loadPending,
        savePending,
        clearPending,
        waitingSince,
    };
})();
