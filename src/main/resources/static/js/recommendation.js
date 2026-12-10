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
    function renderResults(host, items) {
        host.replaceChildren(
            api.element('h2', items.length ? items.length + ' lựa chọn phù hợp' : 'Kết quả', 'results-title'),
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
    } catch (error) {
        window.storeToast?.(error.message);
    }
})();
