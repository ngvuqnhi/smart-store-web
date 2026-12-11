'use strict';
// Sản phẩm yêu thích: nút trái tim ở mọi trang và trang /favorites.
(async () => {
    const api = window.storeApi;
    try {
        await api.ready;
        if (api.isAdmin()) return;
        const customer = api.state.user?.role === 'CUSTOMER';
        let favorites = new Set(customer ? await api.request('/api/v1/favorites/ids') : []);
        const pending = new Set();

        function paint() {
            for (const button of document.querySelectorAll('[data-favorite]')) {
                const on = favorites.has(button.dataset.favorite);
                button.setAttribute('aria-pressed', String(on));
                const label = button.querySelector('[data-favorite-label]');
                if (label) label.textContent = on ? 'Đã yêu thích' : 'Yêu thích';
            }
            for (const count of document.querySelectorAll('[data-favorites-count]')) {
                count.textContent = favorites.size;
                count.hidden = !favorites.size;
            }
        }

        async function toggle(id) {
            if (pending.has(id)) return;
            pending.add(id);
            const adding = !favorites.has(id);
            try {
                await api.request('/api/v1/favorites/' + encodeURIComponent(id), {method: adding ? 'PUT' : 'DELETE'});
                favorites = new Set(favorites);
                if (adding) favorites.add(id);
                else favorites.delete(id);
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
