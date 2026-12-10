'use strict';
// Giỏ nhu cầu: nút "Thêm vào giỏ" ở mọi trang, số đếm trên header và trang /cart.
(async () => {
    const api = window.storeApi;
    try {
        await api.ready;
        if (api.isAdmin()) return;
        let cart = {items: []};
        const itemHost = document.getElementById('cart-items');
        function unavailableReason(item) {
            if (!item.offer) return 'Tin đăng không còn trên catalog (nhà bán vừa cập nhật)';
            if (!item.offer.active) return 'Nhà bán đang tạm ẩn';
            if (item.offer.price == null) return 'Chưa có giá';
            if (item.offer.availability === 'OUT_OF_STOCK') return 'Hết hàng';
            if (item.offer.availability === 'PRE_ORDER') return 'Hàng đặt trước';
            return 'Chưa rõ tình trạng hàng';
        }
        function itemRow(item) {
            const row = api.element(
                'article',
                undefined,
                'panel cart-item' + (item.available ? '' : ' is-unavailable'),
            );
            const details = api.element('div');
            if (item.productId) {
                const link = api.element('a', item.productName || 'Sản phẩm');
                link.href = api.productUrl(item.productId);
                details.append(link);
            } else {
                details.append(api.element('strong', item.productName || 'Mã tin đăng ' + item.offerId));
            }
            if (item.offer) {
                details.append(api.element('p', item.offer.supplierName + ' · ' + api.money(item.offer.price)));
            }
            let status = unavailableReason(item);
            if (item.available) status = item.offer.availability === 'LOW_STOCK' ? 'Sắp hết hàng' : 'Còn hàng';
            details.append(api.element('p', status, item.available ? undefined : 'cart-item-status'));
            const controls = api.element('div', undefined, 'cart-item-controls');
            const input = api.element('input');
            input.type = 'number';
            input.min = '1';
            input.max = '99';
            input.value = item.quantity;
            input.setAttribute('aria-label', 'Số lượng ' + (item.productName || item.offerId));
            input.disabled = !item.available;
            const remove = api.element('button', 'Xóa', 'button');
            remove.type = 'button';
            input.addEventListener('change', () => {
                const wanted = Number(input.value);
                if (!Number.isInteger(wanted) || wanted < 1 || wanted > 99) {
                    window.storeToast?.('Số lượng phải là số nguyên từ 1 đến 99.');
                    input.value = item.quantity;
                    return;
                }
                mutate('/items/' + encodeURIComponent(item.offerId), 'PUT', {quantity: wanted});
            });
            remove.addEventListener('click', () => mutate('/items/' + encodeURIComponent(item.offerId), 'DELETE'));
            controls.append(input, remove);
            if (item.available) controls.append(api.element('strong', api.money(item.subtotal)));
            row.append(details, controls);
            return row;
        }
        function render() {
            const quantity = cart.quantity || 0;
            document.querySelectorAll('[data-cart-count]').forEach(node => {
                node.textContent = quantity;
                node.hidden = !quantity;
            });
            if (!itemHost) return;
            itemHost.replaceChildren();
            const unavailable = cart.items.filter(item => !item.available);
            for (const item of cart.items.filter(i => i.available)) itemHost.append(itemRow(item));
            if (unavailable.length) {
                itemHost.append(
                    api.element('h2', 'Sản phẩm không khả dụng (' + unavailable.length + ')', 'cart-unavailable-title'),
                );
                for (const item of unavailable) itemHost.append(itemRow(item));
            }
            document.getElementById('cart-empty').hidden = cart.items.length > 0;
            document.getElementById('cart-content').hidden = cart.items.length === 0;
            document.getElementById('cart-quantity').textContent = quantity;
            document.getElementById('cart-total').textContent = api.money(cart.total);
            document.getElementById('cart-incomplete').hidden = cart.completeTotal;
        }
        let queue = Promise.resolve();
        function mutate(path, method, body) {
            const run = queue.then(() => send(path, method, body));
            queue = run;
            return run;
        }
        async function send(path, method, body) {
            try {
                if (typeof body === 'function') body = body();
                cart = await api.request('/api/v1/cart' + path, {method, body});
                render();
                window.storeToast?.('Đã lưu giỏ nhu cầu.');
                return true;
            } catch (error) {
                window.storeToast?.(error.message);
                try {
                    if (api.state.user) {
                        cart = await api.request('/api/v1/cart');
                        render();
                    }
                } catch {}
                return false;
            }
        }
        const cartReady = api.state.user
            ? api.request('/api/v1/cart').then(data => {
                  cart = data;
                  render();
              })
            : Promise.resolve();
        document.addEventListener('click', async event => {
            const button = event.target.closest('[data-add-cart]');
            if (!button || button.disabled) return;
            if (!api.state.user) {
                api.navigate(api.authUrl('/login'));
                return;
            }
            button.disabled = true;
            try {
                await cartReady;
                const offer = button.dataset.addCart;
                const saved = await mutate('/items/' + offer, 'PUT', () => {
                    const old = cart.items.find(i => i.offerId === offer);
                    return {quantity: Math.min(99, (old?.quantity || 0) + 1)};
                });
                if (saved) window.storeTrack?.('add_to_cart', {offer});
            } catch (error) {
                window.storeToast?.(error.message);
            } finally {
                button.disabled = false;
            }
        });
        await cartReady;
    } catch (error) {
        window.storeToast?.(error.message);
    }
})();
