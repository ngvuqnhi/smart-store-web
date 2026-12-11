'use strict';
// Trợ lý mua sắm: khung chat ở góc màn hình, gửi câu hỏi và mở lại hội thoại đã lưu.
(async () => {
    const api = window.storeApi;
    try {
        await api.ready;
        const panel = document.getElementById('chatbot-panel');
        const log = document.getElementById('chatbot-log');
        const toggle = document.getElementById('chatbot-toggle');
        const form = document.getElementById('chatbot-form');
        const input = document.getElementById('chatbot-input');
        if (!panel) return;
        if (api.isAdmin()) {
            toggle.hidden = true;
            return;
        }
        const newButton = document.getElementById('chatbot-new');
        let conversation = null;
        let fresh = false;
        if (newButton) newButton.hidden = !api.state.user;
        // Câu trả lời AI có xuống dòng và **in đậm**; dựng bằng DOM để không chèn HTML lạ.
        function richText(text) {
            const box = api.element('div', undefined, 'chatbot-text');
            for (const part of String(text ?? '').split(/(\*\*[^*\n]+\*\*)/)) {
                if (/^\*\*[^*\n]+\*\*$/.test(part)) box.append(api.element('strong', part.slice(2, -2)));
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
                        cell.append(
                            api.element('p', 'Lưu ý: ' + product.limitations.join('; '), 'chatbot-product-limit'),
                        );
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
        // Câu hỏi gợi ý chỉ hiện khi hội thoại còn trống, để khung chat có chỗ cho câu trả lời dài.
        const quick = document.getElementById('chatbot-quick');
        function syncQuick() {
            if (quick) quick.hidden = Boolean(log.querySelector('.chatbot-message'));
            panel.classList.toggle('has-table', Boolean(log.querySelector('.chatbot-table')));
            document.dispatchEvent(new Event('favorites-refresh'));
        }
        function render(messages) {
            log.replaceChildren(...messages.map(messageRow));
            log.scrollTop = log.scrollHeight;
            syncQuick();
        }
        // AI mất khoảng nửa phút mỗi lượt: hiện câu vừa hỏi và đồng hồ chờ để người dùng biết vẫn đang chạy.
        function showPending(content) {
            log.querySelector('.chatbot-welcome')?.remove();
            log.append(messageRow({sender: 'USER', content}));
            syncQuick();
            const pending = api.element('div', 'Trợ lý đang tìm sản phẩm…', 'chatbot-pending muted');
            pending.setAttribute('role', 'status');
            log.append(pending);
            log.scrollTop = log.scrollHeight;
            const started = Date.now();
            const timer = setInterval(() => {
                pending.textContent =
                    'Trợ lý đang tìm sản phẩm… ' + Math.round((Date.now() - started) / 1000) + ' giây';
            }, 1000);
            return () => {
                clearInterval(timer);
                pending.remove();
            };
        }
        toggle.addEventListener('click', async () => {
            panel.hidden = !panel.hidden;
            toggle.setAttribute('aria-expanded', String(!panel.hidden));
            if (panel.hidden) return;
            if (!api.state.user) {
                log.replaceChildren(api.element('p', 'Đăng nhập để lưu và tiếp tục hội thoại.'));
                const link = api.element('a', 'Đăng nhập');
                link.href = api.authUrl('/login');
                log.append(link);
                return;
            }
            window.storeTrack?.('chatbot_open');
            try {
                if (!conversation && !fresh) {
                    const latest = (await api.request('/api/v1/conversations'))[0]?.id;
                    if (!fresh) conversation ||= latest;
                }
                if (conversation && !fresh) {
                    const requested = conversation;
                    const messages = await api.request('/api/v1/conversations/' + requested + '/messages');
                    if (!fresh && conversation === requested) render(messages);
                }
            } catch (error) {
                window.storeToast?.(error.message);
            }
            input.focus();
        });
        document.getElementById('chatbot-close').addEventListener('click', () => {
            panel.hidden = true;
            toggle.setAttribute('aria-expanded', 'false');
        });
        let sending = false;
        newButton?.addEventListener('click', () => {
            if (sending) return;
            conversation = null;
            fresh = true;
            log.replaceChildren(
                api.element('p', 'Cuộc trò chuyện mới. Bạn đang tìm sản phẩm gì?', 'chatbot-welcome muted'),
            );
            input.value = '';
            syncQuick();
            input.focus();
        });
        form.addEventListener('submit', async event => {
            event.preventDefault();
            if (!api.state.user) {
                api.navigate(api.authUrl('/login'));
                return;
            }
            const content = input.value.trim();
            if (!content || sending) return;
            sending = true;
            const button = form.querySelector('button');
            button.disabled = true;
            if (newButton) newButton.disabled = true;
            let stopPending = null;
            try {
                if (!conversation) {
                    const created = await api.request('/api/v1/conversations', {
                        method: 'POST',
                        body: {title: content.slice(0, 200)},
                    });
                    // eslint-disable-next-line require-atomic-updates
                    conversation = created.id;
                    fresh = false;
                }
                const target = conversation;
                stopPending = showPending(content);
                const messages = await api.request('/api/v1/conversations/' + target + '/messages', {
                    method: 'POST',
                    body: {content},
                });
                // Người dùng đã chuyển sang hội thoại khác trong lúc chờ: tin vẫn lưu vào hội thoại cũ, không vẽ đè.
                if (fresh || conversation !== target) return;
                render(messages);
                if (input.value.trim() === content) input.value = '';
            } catch (error) {
                window.storeToast?.(error.message);
            } finally {
                stopPending?.();
                // eslint-disable-next-line require-atomic-updates
                sending = false;
                button.disabled = false;
                if (newButton) newButton.disabled = false;
            }
        });
        document.querySelectorAll('[data-chat-prompt]').forEach(button =>
            button.addEventListener('click', () => {
                input.value = button.dataset.chatPrompt;
                form.requestSubmit();
            }),
        );
        window.storeOpenConversation = async id => {
            conversation = id;
            fresh = false;
            panel.hidden = false;
            toggle.setAttribute('aria-expanded', 'true');
            const messages = await api.request('/api/v1/conversations/' + id + '/messages');
            if (!fresh && conversation === id) render(messages);
        };
    } catch (error) {
        window.storeToast?.(error.message);
    }
})();
