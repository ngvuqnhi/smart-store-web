'use strict';
// Phần dùng chung của trợ lý (khung chat góc màn hình và trang /assistant): vẽ tin nhắn, thẻ sản phẩm AI gợi ý,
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
    // Giỏ nhận đúng chào bán đang hiện trên thẻ (giá tốt nhất) khi chào bán đó có giá.
    function productActions(store) {
        const shown = store.bestOffer;
        const name = store.name || 'sản phẩm';
        const actions = api.element('div', undefined, 'chatbot-actions');
        const save = api.element('button', undefined, 'button button-small favorite-button');
        save.type = 'button';
        save.dataset.favorite = store.productId;
        save.setAttribute('aria-pressed', 'false');
        save.setAttribute('aria-label', 'Lưu ' + name + ' vào Yêu thích');
        save.append(api.icon('heart'), api.element('span', 'Lưu', undefined));
        actions.append(save);
        if (shown?.id && shown.price != null) {
            const add = api.element('button', undefined, 'button button-small button-primary');
            add.type = 'button';
            add.dataset.addCart = shown.id;
            add.setAttribute('aria-label', 'Thêm ' + name + ' tại ' + shown.supplierName + ' vào giỏ');
            add.append(api.icon('cart'), api.element('span', 'Thêm vào giỏ'));
            actions.append(add);
        }
        return actions;
    }
    function freshness(offer) {
        const fresh = offer.freshness;
        if (!fresh?.label) return null;
        const tag = api.element('span', fresh.label, 'data-freshness ' + (fresh.state || 'unknown'));
        if (fresh.detail) tag.title = fresh.detail;
        return tag;
    }
    // "tại <nhà bán>": tên nhà bán mở trang nhà bán.
    function atSupplier(offer) {
        const line = api.element('span', 'tại ', 'chatbot-supplier');
        if (offer.supplierId) {
            const link = api.element('a', offer.supplierName);
            link.href = '/suppliers/' + encodeURIComponent(offer.supplierId);
            line.append(link);
        } else {
            line.append(document.createTextNode(offer.supplierName || ''));
        }
        return line;
    }
    // Một giá duy nhất, đúng như trang chi tiết và thẻ sản phẩm: giá tốt nhất (máy mới trước máy trưng bày), kèm nhà bán
    // và độ mới.
    function priceBlock(store) {
        const box = api.element('div', undefined, 'chatbot-card-price');
        const best = store.bestOffer;
        box.append(api.element('strong', api.money(best?.price)));
        if (best) {
            box.append(atSupplier(best));
            if (best.displayUnit) box.append(api.element('span', 'Hàng trưng bày', 'tag display-unit'));
            const fresh = freshness(best);
            if (fresh) box.append(fresh);
        }
        return box;
    }
    function notes(product, body) {
        if (product.reason) body.append(api.element('p', 'Vì sao: ' + product.reason, 'chatbot-reason'));
        if (product.limitations?.length) {
            body.append(api.element('p', 'Lưu ý: ' + product.limitations.join('; '), 'chatbot-product-limit'));
        }
    }
    function specList(specs) {
        if (!specs?.length) return null;
        const list = api.element('ul', undefined, 'chatbot-card-specs');
        for (const spec of specs) list.append(api.element('li', spec));
        return list;
    }
    // Thẻ của một sản phẩm AI gợi ý: tên, ảnh, hãng, số nơi bán, giá, nhà bán và cấu hình lấy từ Smart Store
    // (product.store); AI chỉ cho lý do và lưu ý.
    function productCard(product, index) {
        const store = product.store;
        const card = api.element('li', undefined, 'chatbot-card');
        card.append(api.element('span', String(index + 1), 'chatbot-rank'));
        if (store?.imageUrl) {
            const image = api.element('img', undefined, 'chatbot-thumb');
            image.src = store.imageUrl;
            image.alt = '';
            image.loading = 'lazy';
            card.append(image);
        }
        const body = api.element('div', undefined, 'chatbot-card-body');
        const link = api.element('a', store?.name || product.name || 'Sản phẩm', 'chatbot-product-name');
        const meta = [];
        if (store) {
            link.href = api.productUrl(store.productId);
            if (store.brand) meta.push(store.brand);
            if (store.retailerCount > 0) meta.push(store.retailerCount + ' nơi bán');
        } else {
            // Chưa đọc được catalog (lỗi tạm thời): chỉ có tên để tìm; giá và thông số chỉ lấy từ Smart Store.
            link.href = '/products?q=' + encodeURIComponent(product.name || '');
        }
        body.append(link);
        if (meta.length) body.append(api.element('small', meta.join(' · '), 'muted'));
        if (store) {
            body.append(priceBlock(store));
        } else {
            body.append(
                api.element(
                    'small',
                    'Chưa đọc được giá và thông số trên Smart Store, bạn tải lại sau ít phút.',
                    'chatbot-external',
                ),
            );
        }
        const specs = specList(store?.specs);
        if (specs) body.append(specs);
        notes(product, body);
        if (store) body.append(productActions(store));
        card.append(body);
        return card;
    }
    // Sản phẩm AI gợi ý dạng thẻ. Sản phẩm Smart Store không có đã bị server bỏ (hiddenCount), chỉ ghi một dòng.
    function suggestionCards(details, title) {
        const section = api.element('section', undefined, 'chatbot-cards');
        const heading = api.element('h3', title + ' (' + details.products.length + ')', 'chatbot-cards-title');
        section.append(heading);
        const list = api.element('ol', undefined, 'chatbot-card-list');
        details.products.forEach((product, index) => list.append(productCard(product, index)));
        section.append(list);
        if (details.hiddenCount > 0) section.append(hiddenNote(details.hiddenCount));
        return section;
    }
    function hiddenNote(count) {
        return api.element(
            'p',
            count + ' sản phẩm trợ lý nhắc đến hiện không có trên Smart Store nên không hiển thị.',
            'chatbot-hidden-note',
        );
    }
    // Cách hiện theo trạng thái AI trả về (báo cáo mục 4.4.4): recommended hiện câu trả lời và thẻ sản phẩm;
    // clarification_needed chỉ hiện câu hỏi lại để người dùng trả lời tiếp; no_match báo không có sản phẩm đáp ứng;
    // source_unavailable báo thử lại; insufficient_evidence ghi rõ giới hạn dữ liệu trước các thẻ tham khảo.
    const STATUS_VIEW = {
        clarification_needed: {cards: false},
        no_match: {
            cards: false,
            note: 'Chưa có sản phẩm trên Smart Store đáp ứng các điều kiện bạn đưa ra. Bạn thử nới ngân sách hoặc bớt điều kiện nhé.',
        },
        // Server đã thay câu trả lời bằng lời báo thử lại (AdvisorChatProvider.UNAVAILABLE).
        source_unavailable: {cards: false},
        insufficient_evidence: {
            note: 'Dữ liệu hiện có chưa đủ để trợ lý khẳng định. Bạn xem kỹ thông số ở trang sản phẩm trước khi mua.',
            caption: 'Sản phẩm tham khảo',
        },
    };
    function detailsBlock(details) {
        const nodes = [];
        const view = STATUS_VIEW[details.status] || {};
        if (details.steps?.length) {
            const steps = api.element('details', undefined, 'chatbot-steps');
            steps.append(api.element('summary', 'Các bước đã thực hiện (' + details.steps.length + ')'));
            const list = api.element('ol');
            for (const step of details.steps) list.append(api.element('li', step));
            steps.append(list);
            nodes.push(steps);
        }
        if (view.note) nodes.push(api.element('p', view.note, 'chatbot-status-note'));
        if (view.cards !== false) {
            if (details.products?.length) nodes.push(suggestionCards(details, view.caption || 'Sản phẩm gợi ý'));
            else if (details.hiddenCount > 0) nodes.push(hiddenNote(details.hiddenCount));
        }
        return nodes;
    }
    function messageRow(message) {
        const mine = message.sender === 'USER';
        const row = api.element('div', undefined, 'chatbot-message' + (mine ? ' is-mine' : ''));
        row.append(api.element('strong', mine ? 'Bạn' : 'Trợ lý', 'chatbot-sender'), richText(message.content));
        if (!mine && message.details) row.append(...detailsBlock(message.details));
        return row;
    }

    // Câu hỏi đang chờ AI trả lời (thường dưới 2 phút, lâu hơn khi máy chủ AI vừa khởi động): {conversation, started}.
    // Server vẫn xử lý và lưu câu trả lời (hoặc câu báo lỗi) dù trình duyệt đã chuyển trang hay request bị ngắt, nên
    // trang sau đọc lại mục này để tiếp tục chờ. Giới hạn phủ cả lần server thử gọi AI lại.
    const PENDING_KEY = 'smart-store-chat-pending';
    const PENDING_LIMIT = 10 * 60 * 1000;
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

    /**
     * Nút "Gửi lại" dưới tin cuối khi câu hỏi chưa có trả lời: trợ lý trả lời lỗi ({@code failed}), hoặc câu hỏi đã
     * thôi chờ ({@code waitingOver}, hay gửi đã quá PENDING_LIMIT) mà không có trả lời. Gửi lại đúng câu hỏi đó, để
     * người dùng không phải gõ lại hay bấm gửi liên tục.
     */
    function retryControl(messages, onRetry, waitingOver = false) {
        const last = messages.at(-1);
        let question = null;
        let note = null;
        if (last?.sender === 'ASSISTANT' && last.failed && messages.at(-2)?.sender === 'USER') {
            question = messages.at(-2).content;
        } else if (last?.sender === 'USER' && (waitingOver || waitingSince(messages) === null)) {
            question = last.content;
            note = 'Chưa nhận được câu trả lời của trợ lý.';
        }
        if (!question) return null;
        const box = api.element('div', undefined, 'chatbot-retry');
        if (note) box.append(api.element('span', note, 'muted'));
        const button = api.element('button', 'Gửi lại', 'chatbot-retry-button');
        button.type = 'button';
        button.addEventListener('click', () => onRetry(question));
        box.append(button);
        return box;
    }

    // Mở trợ lý thì nhờ server đánh thức AI (máy chủ AI ngủ khi lâu không dùng, mất khoảng nửa phút để khởi động),
    // để câu hỏi đầu không phải chờ thêm. Mỗi trang gọi một lần; lỗi thì bỏ qua vì không ảnh hưởng việc chat.
    let warmedUp = false;
    function warmUp() {
        if (warmedUp) return;
        warmedUp = true;
        api.request('/api/v1/conversations/warm-up', {method: 'POST'}).catch(() => {});
    }

    window.storeChat = {
        warmUp,
        messageRow,
        retryControl,
        PENDING_LIMIT,
        pollMs: () => window.storeChatPollMs || 4000,
        loadPending,
        savePending,
        clearPending,
        waitingSince,
    };
})();
