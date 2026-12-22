'use strict';
// Sản phẩm yêu thích: nút trái tim ở mọi trang và trang /favorites.
(async () => {
    const api = window.storeApi;
    try {
        await api.ready;
        if (api.isAdmin()) return;
        const customer = api.state.user?.role === 'CUSTOMER';
        // ids gồm cả mã cùng model với sản phẩm đã lưu (cùng sản phẩm ở nhà bán khác); count là số sản phẩm đã lưu.
        const saved = customer ? await api.request('/api/v1/favorites/state') : {count: 0, ids: []};
        let favorites = new Set(saved.ids);
        let count = saved.count;
        const pending = new Set();

        function paint() {
            for (const button of document.querySelectorAll('[data-favorite]')) {
                const on = favorites.has(button.dataset.favorite);
                button.setAttribute('aria-pressed', String(on));
                const label = button.querySelector('[data-favorite-label]');
                if (label) label.textContent = on ? 'Đã yêu thích' : 'Yêu thích';
            }
            for (const badge of document.querySelectorAll('[data-favorites-count]')) {
                badge.textContent = count;
                badge.hidden = !count;
            }
        }

        async function toggle(id) {
            if (pending.has(id)) return;
            pending.add(id);
            const adding = !favorites.has(id);
            try {
                const state = await api.request('/api/v1/favorites/' + encodeURIComponent(id), {
                    method: adding ? 'PUT' : 'DELETE',
                });
                favorites = new Set(favorites);
                for (const same of [id, ...(state?.sameModel ?? [])]) {
                    if (adding) favorites.add(same);
                    else favorites.delete(same);
                }
                if (typeof state?.count === 'number') count = state.count;
                paint();
                window.storeToast?.(adding ? 'Đã lưu vào Yêu thích.' : 'Đã bỏ khỏi Yêu thích.');
                return adding;
            } catch (error) {
                window.storeToast?.(error.message);
                return null;
            } finally {
                pending.delete(id);
            }
        }

        document.addEventListener('click', async event => {
            const button = event.target.closest('[data-favorite]');
            if (!button) return;
            event.preventDefault();
            if (!customer) {
                api.navigate(api.authUrl('/login'));
                return;
            }
            const result = await toggle(button.dataset.favorite);
            const removed = new CustomEvent('favorite-removed', {detail: button.dataset.favorite});
            if (result === false) document.dispatchEvent(removed);
        });
        paint();
        // Nút yêu thích vẽ sau khi tải trang (ví dụ bảng gợi ý trong chat) xin vẽ lại trạng thái.
        document.addEventListener('favorites-refresh', paint);

        const grid = document.getElementById('favorites-grid');
        if (grid && customer) setupPage(grid);
    } catch (error) {
        window.storeToast?.(error.message);
    }

    function setupPage(grid) {
        const empty = document.getElementById('favorites-empty');
        const toolbar = document.querySelector('[data-favorites-toolbar]');
        const total = document.querySelector('[data-favorites-total]');
        document.querySelector('[data-favorites-sort]')?.addEventListener('change', event => {
            event.target.form.requestSubmit();
        });
        document.addEventListener('favorite-removed', event => {
            for (const button of grid.querySelectorAll('[data-favorite]')) {
                if (button.dataset.favorite === event.detail) button.closest('.product-card')?.remove();
            }
            const count = grid.querySelectorAll('.product-card').length;
            if (total) total.textContent = count;
            if (toolbar) toolbar.hidden = count === 0;
            if (empty) empty.hidden = count > 0;
        });
    }
})();
