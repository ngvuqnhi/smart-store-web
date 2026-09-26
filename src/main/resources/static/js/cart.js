'use strict';
(() => {
    const storageKey = 'smart-store.cart.v1';
    let memoryCart = {};
    let storageAvailable = true;
    const money = value => new Intl.NumberFormat('vi-VN').format(value) + ' ₫';
    function readCart() {
        if (!storageAvailable) return memoryCart;
        try {
            const raw = JSON.parse(localStorage.getItem(storageKey) || '{}');
            if (!raw || Array.isArray(raw) || typeof raw !== 'object') return {};
            memoryCart = Object.fromEntries(Object.entries(raw).filter(([id, quantity]) =>
                /^[a-z0-9-]{1,100}$/.test(id) && Number.isSafeInteger(quantity) && quantity > 0 && quantity <= 99));
            return memoryCart;
        } catch { storageAvailable = false; return memoryCart; }
    }
    function saveCart(cart) {
        memoryCart = cart;
        try { localStorage.setItem(storageKey, JSON.stringify(cart)); }
        catch { storageAvailable = false; }
        updateCount(cart);
    }
    function updateCount(cart) {
        const total = Object.values(cart).reduce((sum, count) => sum + count, 0);
        document.querySelectorAll('[data-cart-count]').forEach(badge => {
            badge.textContent = total > 99 ? '99+' : String(total);
            badge.hidden = total === 0;
        });
    }
    document.addEventListener('click', event => {
        const button = event.target.closest('[data-add-cart]');
        if (!button || button.disabled) return;
        const cart = readCart();
        const id = button.dataset.addCart;
        const limit = Math.min(99, Number(button.dataset.cartStock));
        if (!Number.isInteger(limit) || limit <= 0) return;
        if ((cart[id] || 0) >= limit) { window.storeToast?.('Đã đạt số lượng còn hàng của chào bán này.'); return; }
        cart[id] = (cart[id] || 0) + 1;
        saveCart(cart);
        window.storeToast?.(storageAvailable ? 'Đã thêm vào giỏ nhu cầu mua sắm.' : 'Đã thêm tạm thời. Trình duyệt đang chặn lưu giỏ; dữ liệu sẽ mất khi tải lại.');
    });
    const items = document.getElementById('cart-items');
    const catalog = new Map([...document.querySelectorAll('#cart-catalog [data-offer-id]')].map(el => [el.dataset.offerId, el.dataset]));
    function element(tag, className, text) {
        const node = document.createElement(tag);
        if (className) node.className = className;
        if (text !== undefined) node.textContent = text;
        return node;
    }
    function renderCart(focusTarget) {
        if (!items) return;
        const cart = readCart();
        let changed = false;
        for (const [id, quantity] of Object.entries(cart)) {
            const offer = catalog.get(id);
            if (!offer || Number(offer.stock) === 0) { delete cart[id]; changed = true; }
            else if (quantity > Math.min(99, Number(offer.stock))) { cart[id] = Math.min(99, Number(offer.stock)); changed = true; }
        }
        if (changed) { saveCart(cart); window.storeToast?.('Giỏ đã được cập nhật theo tình trạng hàng minh họa.'); }
        items.replaceChildren();
        let count = 0;
        let total = 0;
        for (const [id, quantity] of Object.entries(cart)) {
            const offer = catalog.get(id);
            count += quantity;
            total += Number(offer.price) * quantity;
            const row = element('article', 'panel cart-item');
            const visual = element('div', 'cart-item-icon');
            visual.setAttribute('aria-hidden', 'true');
            const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
            const use = document.createElementNS('http://www.w3.org/2000/svg', 'use');
            const iconsUrl = new URL(document.querySelector('script[src$="/js/cart.js"]').src);
            iconsUrl.pathname = iconsUrl.pathname.replace(/\/js\/cart\.js$/, '/images/icons.svg');
            iconsUrl.hash = offer.icon;
            use.setAttribute('href', iconsUrl.href);
            svg.append(use); visual.append(svg);
            const info = element('div');
            const heading = element('h2');
            const link = element('a', '', offer.name); link.href = offer.url;
            heading.append(link);
            info.append(heading, element('p', '', offer.supplier + ' · ' + money(Number(offer.price))));
            const controls = element('div', 'quantity-control');
            const output = element('output', '', String(quantity));
            output.setAttribute('aria-label', 'Số lượng ' + offer.name);
            const makeButton = (label, text, action, disabled) => {
                const button = element('button', '', text);
                button.type = 'button'; button.setAttribute('aria-label', label + ' ' + offer.name);
                button.dataset.cartId = id; button.dataset.cartAction = action; button.disabled = disabled;
                return button;
            };
            controls.append(makeButton('Giảm số lượng', '−', 'decrease', quantity === 1), output,
                makeButton('Tăng số lượng', '+', 'increase', quantity >= Math.min(99, Number(offer.stock))));
            info.append(controls);
            const end = element('div', 'cart-item-end');
            const remove = makeButton('Xóa', 'Xóa', 'remove', false); remove.className = 'remove-item';
            end.append(element('strong', 'price', money(Number(offer.price) * quantity)), remove);
            row.append(visual, info, end); items.append(row);
        }
        document.getElementById('cart-empty').hidden = count > 0;
        document.getElementById('cart-content').hidden = count === 0;
        document.getElementById('cart-quantity').textContent = String(count);
        document.getElementById('cart-total').textContent = money(total);
        updateCount(cart);
        if (focusTarget) {
            const buttons = [...items.querySelectorAll('button')];
            const next = buttons.find(b => b.dataset.cartId === focusTarget.id && b.dataset.cartAction === focusTarget.action && !b.disabled)
                || buttons.find(b => b.dataset.cartId === focusTarget.id && !b.disabled) || buttons.find(b => !b.disabled)
                || document.querySelector('#cart-empty a');
            next?.focus();
        }
    }
    items?.addEventListener('click', event => {
        const button = event.target.closest('[data-cart-action]');
        if (!button || button.disabled) return;
        const {cartId: id, cartAction: action} = button.dataset;
        const cart = readCart();
        if (!cart[id]) return;
        if (action === 'remove') delete cart[id];
        if (action === 'increase') cart[id] = Math.min(cart[id] + 1, 99, Number(catalog.get(id).stock));
        if (action === 'decrease') cart[id] = Math.max(1, cart[id] - 1);
        saveCart(cart); renderCart({id, action});
        window.storeToast?.(action === 'remove' ? 'Đã xóa sản phẩm khỏi giỏ.' : 'Đã cập nhật số lượng.');
    });
    window.addEventListener('storage', event => { if (event.key === storageKey || event.key === null) { updateCount(readCart()); renderCart(); } });
    updateCount(readCart()); renderCart();
})();
