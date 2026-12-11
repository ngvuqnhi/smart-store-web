'use strict';
// Trang đề xuất theo nhu cầu: chọn ngân sách và hiện danh sách gợi ý.
(async () => {
    const api = window.storeApi;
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
    // Nguồn kết quả: trợ lý AI chọn (kèm tóm tắt của AI) hay lọc theo điều kiện (kèm lý do dùng bộ lọc).
    function sourceBox(result) {
        const ai = result.status === 'SUCCESS';
        const box = api.element('div', undefined, 'results-source' + (ai ? ' is-ai' : ''));
        const label = ai
            ? result.personalized
                ? 'Trợ lý AI chọn · theo hồ sơ sở thích của bạn'
                : 'Trợ lý AI chọn'
            : 'Gợi ý theo bộ lọc';
        box.append(api.element('span', label, 'results-badge'));
        if (result.note) box.append(api.element('p', result.note, 'results-note'));
        return box;
    }
    function cardActions(item) {
        const actions = api.element('div', undefined, 'result-actions');
        const name = item.productName || 'sản phẩm';
        if (item.productId) {
            const save = api.element('button', undefined, 'button button-small favorite-button');
            save.type = 'button';
            save.dataset.favorite = item.productId;
            save.setAttribute('aria-pressed', 'false');
            save.setAttribute('aria-label', 'Lưu ' + name + ' vào Yêu thích');
            save.append(api.icon('heart'), api.element('span', 'Lưu'));
            actions.append(save);
        }
        const add = api.element('button', 'Thêm vào giỏ', 'button button-small button-primary');
        add.type = 'button';
        add.dataset.addCart = item.offerId;
        add.setAttribute('aria-label', 'Thêm ' + name + ' vào giỏ');
        actions.append(add);
        return actions;
    }
    function renderResults(host, result) {
        const items = result.items || [];
        host.replaceChildren(
            api.element('h2', items.length ? items.length + ' lựa chọn phù hợp' : 'Kết quả', 'results-title'),
            sourceBox(result),
        );
        if (!items.length) {
            host.append(
                api.element(
                    'p',
                    'Không có lựa chọn nào khớp điều kiện. Thử tăng ngân sách, chọn "Tất cả danh mục" hoặc bỏ yêu cầu hãng, RAM, ổ cứng.',
                    'notice',
                ),
            );
            return;
        }
        const shared = items.every(item => item.reason === items[0].reason) ? items[0].reason : null;
        if (shared) host.append(api.element('p', shared, 'results-reason muted'));
        const grid = api.element('div', undefined, 'result-grid');
        items.forEach((item, index) => {
            const card = api.element('article', undefined, 'panel result-card');
            const title = api.element('h3');
            const link = api.element('a', item.productName || item.productId);
            link.href = api.productUrl(item.productId);
            title.append(link);
            card.append(
                api.element('span', '#' + (index + 1), 'result-rank'),
                title,
                api.element('p', item.supplierName, 'result-meta'),
                api.element('p', api.money(item.priceSnapshot), 'result-price'),
                ...(shared ? [] : [api.element('p', item.reason, 'result-reason')]),
                cardActions(item),
            );
            grid.append(card);
        });
        host.append(grid);
        document.dispatchEvent(new Event('favorites-refresh'));
        host.scrollIntoView?.({block: 'start', behavior: 'smooth'});
    }
    function showLoading(host) {
        const box = api.element('div', undefined, 'panel results-loading');
        box.setAttribute('role', 'status');
        box.append(
            api.element('span', undefined, 'loading-dot'),
            api.element(
                'p',
                'Đang tìm lựa chọn phù hợp… Trợ lý AI đọc nhu cầu và so sánh sản phẩm, có thể mất tới một phút.',
            ),
        );
        host.replaceChildren(box);
    }
    try {
        await api.ready;
        const form = document.getElementById('recommendation-form');
        if (form && api.isAdmin()) {
            for (const control of form.elements) control.disabled = true;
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
            const host = document.getElementById('recommendation-results');
            const label = button.textContent;
            button.disabled = true;
            button.textContent = 'Đang tìm…';
            status.textContent = '';
            showLoading(host);
            try {
                const data = new FormData(form);
                const preferences = {};
                for (const name of ['brand', 'ram', 'storage']) {
                    const value = String(data.get(name) || '').trim();
                    if (value) preferences[name] = value;
                }
                const result = await api.request('/api/v1/recommendations', {
                    method: 'POST',
                    body: {
                        categoryId: data.get('categoryId') || null,
                        maxBudget: data.get('maxBudget') || null,
                        needsText: data.get('needsText') || null,
                        preferences,
                    },
                });
                renderResults(host, result);
                status.textContent = api.state.user
                    ? 'Đã lưu yêu cầu và kết quả vào lịch sử tài khoản.'
                    : 'Đăng nhập để xem lại lịch sử đề xuất của tài khoản.';
                window.storeTrack?.('recommendation_view');
            } catch (error) {
                host.replaceChildren();
                status.textContent = error.message;
            } finally {
                button.disabled = false;
                button.textContent = label;
            }
        });
    } catch (error) {
        window.storeToast?.(error.message);
    }
})();
