'use strict';
(async () => {
    const api = window.storeApi;
    try {
        await api.ready;
        if (api.isAdmin()) return; // admin chỉ xem: không có giỏ hàng
        let cart = {items: []};
        const itemHost = document.getElementById('cart-items');
        function render() {
            if (cart.removedItems > 0) {
                window.storeToast?.(
                    cart.removedItems +
                        ' món trong giỏ không còn trên catalog (nhà bán vừa cập nhật) nên đã được bỏ khỏi giỏ.',
                );
            }
            const quantity = cart.quantity || 0;
            document.querySelectorAll('[data-cart-count]').forEach(node => {
                node.textContent = quantity;
                node.hidden = !quantity;
            });
            if (!itemHost) return;
            itemHost.replaceChildren();
            for (const item of cart.items) {
                const row = api.element('article', undefined, 'panel cart-item');
                const link = api.element('a', item.productName || 'Sản phẩm');
                link.href = '/products/' + encodeURIComponent(item.productId);
                const available =
                    item.offer.active &&
                    ['IN_STOCK', 'LOW_STOCK'].includes(item.offer.availability) &&
                    item.offer.price != null;
                const details = api.element('div');
                details.append(
                    link,
                    api.element('p', item.offer.supplierName + ' · ' + api.money(item.offer.price)),
                    api.element('p', available ? 'Còn hàng' : 'Không khả dụng hoặc chưa rõ tình trạng'),
                );
                const controls = api.element('div', undefined, 'cart-item-controls');
                const input = api.element('input');
                input.type = 'number';
                input.min = '1';
                input.max = '99';
                input.value = item.quantity;
                input.setAttribute('aria-label', 'Số lượng ' + item.productName);
                input.disabled = !available;
                const remove = api.element('button', 'Xóa', 'button');
                remove.type = 'button';
                input.addEventListener('change', () => {
                    const wanted = Number(input.value);
                    // Server làm tròn 1.5 thành 1 mà không báo; chặn ngay ở đây để người dùng biết.
                    if (!Number.isInteger(wanted) || wanted < 1 || wanted > 99) {
                        window.storeToast?.('Số lượng phải là số nguyên từ 1 đến 99.');
                        input.value = item.quantity;
                        return;
                    }
                    mutate('/items/' + item.offerId, 'PUT', {quantity: wanted});
                });
                remove.addEventListener('click', () => mutate('/items/' + item.offerId, 'DELETE'));
                controls.append(input, remove, api.element('strong', api.money(item.subtotal)));
                row.append(details, controls);
                itemHost.append(row);
            }
            document.getElementById('cart-empty').hidden = cart.items.length > 0;
            document.getElementById('cart-content').hidden = cart.items.length === 0;
            document.getElementById('cart-quantity').textContent = quantity;
            document.getElementById('cart-total').textContent = api.money(cart.total);
            document.getElementById('cart-incomplete').hidden = cart.completeTotal;
        }
        // Trả về true nếu server đã lưu thay đổi.
        async function mutate(path, method, body) {
            try {
                cart = await api.request('/api/v1/cart' + path, {method, body});
                render();
                window.storeToast?.('Đã lưu giỏ nhu cầu.');
                return true;
            } catch (error) {
                window.storeToast?.(error.message);
                // Tải lại giỏ để giao diện khớp với server; nếu cũng lỗi thì giữ thông báo lỗi ban đầu.
                try {
                    if (api.state.user) {
                        cart = await api.request('/api/v1/cart');
                        render();
                    }
                } catch {
                    /* đã báo lỗi ở trên */
                }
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
                location.href = '/login';
                return;
            }
            button.disabled = true;
            try {
                await cartReady;
                const offer = button.dataset.addCart;
                const old = cart.items.find(i => i.offerId === offer);
                const saved = await mutate('/items/' + offer, 'PUT', {
                    quantity: Math.min(99, (old?.quantity || 0) + 1),
                });
                // Chỉ ghi add_to_cart khi thực sự thêm từ nút "Thêm vào giỏ", không khi đổi số lượng trong giỏ.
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
