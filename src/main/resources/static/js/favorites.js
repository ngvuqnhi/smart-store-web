'use strict';
// Sản phẩm yêu thích: nút ♡ trên thẻ, trang chi tiết, trang so sánh; số trên biểu tượng tim ở header; trang /favorites
// giống danh sách "Đã thích" (sắp xếp, bỏ thích, đánh dấu so sánh).
(async () => {
    const api = window.storeApi;
    try {
        await api.ready;
        if (api.isAdmin()) return; // admin chỉ xem cửa hàng: không có danh sách yêu thích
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
                // Giữ Set mới thay vì sửa Set cũ để lần bấm khác đang chờ không thấy trạng thái nửa vời.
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
                api.navigate('/login');
                return;
            }
            const result = await toggle(button.dataset.favorite);
            // Trên trang Yêu thích, bỏ thích thì dòng đó biến khỏi danh sách.
            const removed = new CustomEvent('favorite-removed', {detail: button.dataset.favorite});
            if (result === false) document.dispatchEvent(removed);
        });
        paint();

        const list = document.getElementById('favorites-list');
        if (list && customer) await setupPage(list);
    } catch (error) {
        window.storeToast?.(error.message);
    }

    async function setupPage(list) {
        const empty = document.getElementById('favorites-empty');
        const toolbar = document.querySelector('[data-favorites-toolbar]');
        const total = document.querySelector('[data-favorites-total]');
        const owner = document.querySelector('[data-favorites-owner]');
        const sort = document.querySelector('[data-favorites-sort]');
        let items = await api.request('/api/v1/favorites');
        if (owner) owner.textContent = (api.state.user.fullName || api.state.user.email) + ' · ';

        const price = item => (item.product?.bestOffer?.price == null ? null : Number(item.product.bestOffer.price));
        const orders = {
            recent: () => 0,
            name: (a, b) => a.name.localeCompare(b.name, 'vi'),
            'price-asc': (a, b) => (price(a) ?? Infinity) - (price(b) ?? Infinity),
            'price-desc': (a, b) => (price(b) ?? -Infinity) - (price(a) ?? -Infinity),
        };
        function added(iso) {
            const date = new Date(iso);
            return Number.isNaN(date.getTime()) ? '' : date.toLocaleDateString('vi-VN');
        }
        function row(item, index) {
            const card = item.product;
            const line = api.element('div', undefined, 'favorite-row' + (card ? '' : ' is-unavailable'));
            line.setAttribute('role', 'listitem');
            line.dataset.favoriteRow = item.productId;
            line.append(api.element('span', String(index + 1), 'favorite-index'));
            const media = api.element('span', undefined, 'favorite-thumb');
            if (card?.imageUrl) {
                const img = document.createElement('img');
                img.src = card.imageUrl;
                img.alt = '';
                img.loading = 'lazy';
                img.referrerPolicy = 'no-referrer';
                img.addEventListener('error', () => img.remove());
                media.append(img);
            }
            const info = api.element('span', undefined, 'favorite-info');
            if (card) {
                const name = api.element('a', item.name, 'favorite-name');
                name.href = '/products/' + encodeURIComponent(item.productId);
                info.append(name);
                info.append(api.element('span', [card.brand, card.categoryName].filter(Boolean).join(' · '), 'muted'));
            } else {
                info.append(api.element('strong', item.name, 'favorite-name'));
                info.append(
                    api.element('span', 'Tin đăng không còn trên catalog, bạn có thể bỏ khỏi danh sách', 'muted'),
                );
            }
            const offer = card?.bestOffer;
            const priceCell = api.element('span', undefined, 'favorite-price');
            if (offer) {
                priceCell.append(api.element('strong', api.money(offer.price)));
                const where = card.retailerCount > 1 ? card.retailerCount + ' nơi bán' : offer.supplierName || '';
                const out = offer.availability === 'OUT_OF_STOCK';
                priceCell.append(api.element('span', out ? where + ' · hết hàng' : where, 'muted'));
            }
            const date = api.element('span', added(item.addedAt), 'favorite-date muted');
            const actions = api.element('span', undefined, 'favorite-actions');
            if (card) {
                const compare = api.element('label', undefined, 'compare-check');
                const box = document.createElement('input');
                box.type = 'checkbox';
                box.dataset.compare = item.productId;
                box.dataset.compareName = item.name;
                if (card.imageUrl) box.dataset.compareImage = card.imageUrl;
                box.dataset.compareCategory = card.topCategoryId;
                box.dataset.compareCategoryName = card.topCategoryName;
                compare.append(box, api.element('span', 'So sánh'));
                actions.append(compare);
            }
            const heart = api.element('button', undefined, 'favorite-button favorite-remove');
            heart.type = 'button';
            heart.dataset.favorite = item.productId;
            heart.setAttribute('aria-pressed', 'true');
            heart.setAttribute('aria-label', 'Bỏ ' + item.name + ' khỏi Yêu thích');
            heart.innerHTML = '<svg class="icon"><use href="/images/icons.svg#heart"/></svg>';
            actions.append(heart);
            line.append(media, info, priceCell, date, actions);
            return line;
        }
        function render() {
            const sorted = [...items].sort(orders[sort?.value] || orders.recent);
            list.replaceChildren(...sorted.map(row));
            empty.hidden = items.length > 0;
            toolbar.hidden = items.length === 0;
            total.textContent = items.length + ' sản phẩm';
            window.storeCompare?.sync();
        }
        sort?.addEventListener('change', render);
        document.addEventListener('favorite-removed', event => {
            items = items.filter(item => item.productId !== event.detail);
            render();
        });
        render();
    }
})();
