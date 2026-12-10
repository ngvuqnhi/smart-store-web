'use strict';
// Chọn sản phẩm để so sánh: thanh so sánh ở cuối trang, hộp tìm thêm sản phẩm, và trang /compare.
(() => {
    const KEY = 'smart-store.compare.v1';
    const COLLAPSED = 'smart-store.compare.collapsed';
    const MAX = 3;
    const api = window.storeApi;
    const page = document.querySelector('[data-compare-page]');
    const focused = document.querySelector('.auth-page, .preferences-page, .error-page');

    function read() {
        try {
            const list = JSON.parse(localStorage.getItem(KEY) || '[]');
            return Array.isArray(list) ? list.filter(item => item && typeof item.id === 'string').slice(0, MAX) : [];
        } catch {
            return [];
        }
    }
    function write(list) {
        try {
            localStorage.setItem(KEY, JSON.stringify(list));
        } catch {}
    }
    function collapsed() {
        try {
            return sessionStorage.getItem(COLLAPSED) === '1';
        } catch {
            return false;
        }
    }
    function setCollapsed(on) {
        try {
            sessionStorage.setItem(COLLAPSED, on ? '1' : '0');
        } catch {}
    }
    let selected = read();
    const has = id => selected.some(item => item.id === id);
    const link = list => '/compare?ids=' + list.map(item => encodeURIComponent(item.id)).join(',');
    const toast = message => window.storeToast?.(message);
    const element = api.element;

    /** Sản phẩm đọc từ data-compare-* của nút chọn hoặc cột trên trang so sánh. */
    function itemOf(dataset, id) {
        return {
            id,
            name: dataset.compareName || 'Sản phẩm',
            image: dataset.compareImage || null,
            category: dataset.compareCategory || null,
            categoryName: dataset.compareCategoryName || null,
        };
    }
    function thumbnail(src) {
        const thumb = element('span', undefined, 'compare-tray-thumb');
        if (src) {
            const img = document.createElement('img');
            img.src = src;
            img.alt = '';
            img.referrerPolicy = 'no-referrer';
            img.addEventListener('error', () => img.remove());
            thumb.append(img);
        }
        return thumb;
    }

    function add(item) {
        if (has(item.id)) return false;
        const first = selected[0];
        if (first?.category && item.category && first.category !== item.category) {
            toast(
                'Chỉ so sánh sản phẩm cùng danh mục. Danh sách đang so sánh ' +
                    (first.categoryName || 'danh mục khác') +
                    '; bấm "Xóa hết" trên thanh so sánh để chọn danh mục khác.',
            );
            return false;
        }
        if (selected.length >= MAX) {
            toast('Chỉ so sánh tối đa ' + MAX + ' sản phẩm. Bỏ bớt một sản phẩm trước khi chọn thêm.');
            return false;
        }
        selected = [...selected, item];
        write(selected);
        return true;
    }
    function remove(id) {
        selected = selected.filter(item => item.id !== id);
        write(selected);
    }

    function sync() {
        for (const control of document.querySelectorAll('[data-compare]')) {
            const on = has(control.dataset.compare);
            if (control instanceof HTMLInputElement) control.checked = on;
            else control.setAttribute('aria-pressed', String(on));
        }
        renderTray();
    }
    function toggle(control) {
        if (has(control.dataset.compare)) remove(control.dataset.compare);
        else add(itemOf(control.dataset, control.dataset.compare));
        sync();
    }

    function trayItems() {
        const items = element('ul', undefined, 'compare-tray-items');
        for (const item of selected) {
            const li = element('li', undefined, 'compare-tray-item');
            const name = element('span', item.name, 'compare-tray-name');
            name.title = item.name;
            const close = element('button', '✕', 'compare-tray-remove');
            close.type = 'button';
            close.setAttribute('aria-label', 'Bỏ ' + item.name + ' khỏi so sánh');
            close.addEventListener('click', () => {
                remove(item.id);
                sync();
            });
            li.append(thumbnail(item.image), name, close);
            items.append(li);
        }
        if (selected.length < MAX) {
            const slot = element('li', undefined, 'compare-tray-item is-slot');
            const open = element('button', '+ Thêm sản phẩm', 'compare-tray-add');
            open.type = 'button';
            open.addEventListener('click', () => openPicker());
            slot.append(open);
            items.append(slot);
        }
        return items;
    }
    function trayActions() {
        const actions = element('div', undefined, 'compare-tray-actions');
        const go = element('a', 'So sánh ngay', 'button button-primary button-small');
        if (selected.length >= 2) go.href = link(selected);
        else {
            go.setAttribute('aria-disabled', 'true');
            go.title = 'Chọn thêm ít nhất 1 sản phẩm cùng danh mục';
        }
        const clear = element('button', 'Xóa hết', 'button button-small');
        clear.type = 'button';
        clear.addEventListener('click', () => {
            selected = [];
            write(selected);
            sync();
        });
        if (selected.length < 2) actions.append(element('span', 'Chọn thêm ít nhất 1 sản phẩm', 'compare-tray-hint'));
        actions.append(go, clear);
        return actions;
    }
    /** Thanh so sánh cố định cuối trang; không hiện trên trang so sánh và các trang tài khoản, lỗi. */
    let tray;
    function renderTray() {
        if (page || focused) return;
        document.body.classList.toggle('has-compare-tray', selected.length > 0);
        if (!selected.length) {
            tray?.remove();
            tray = null;
            return;
        }
        if (!tray) {
            tray = element('aside', undefined, 'compare-tray');
            tray.setAttribute('aria-label', 'Sản phẩm đang chọn để so sánh');
            document.body.append(tray);
        }
        const small = collapsed();
        tray.classList.toggle('is-collapsed', small);
        const head = element('div', undefined, 'compare-tray-head');
        const category = selected[0].categoryName ? selected[0].categoryName.toLowerCase() + ' ' : '';
        const fold = element('button', small ? 'Mở rộng ▴' : 'Thu gọn ▾', 'compare-tray-fold');
        fold.type = 'button';
        fold.addEventListener('click', () => {
            setCollapsed(!small);
            renderTray();
        });
        head.append(element('strong', 'So sánh ' + category + '(' + selected.length + ')', 'compare-tray-title'), fold);
        tray.replaceChildren(head, ...(small ? [] : [trayItems()]), trayActions());
    }

    let picker;
    let searchTimer;
    function closePicker() {
        picker?.remove();
        picker = null;
    }
    function openPicker() {
        closePicker();
        const category = selected[0]?.category || '';
        picker = element('div', undefined, 'compare-picker');
        picker.setAttribute('role', 'dialog');
        picker.setAttribute('aria-modal', 'true');
        picker.setAttribute('aria-label', 'Thêm sản phẩm để so sánh');
        const box = element('div', undefined, 'compare-picker-box');
        const head = element('div', undefined, 'compare-picker-head');
        head.append(
            element(
                'h2',
                selected[0]?.categoryName
                    ? 'Thêm ' + selected[0].categoryName.toLowerCase() + ' để so sánh'
                    : 'Thêm sản phẩm để so sánh',
            ),
        );
        const close = element('button', '✕', 'compare-picker-close');
        close.type = 'button';
        close.setAttribute('aria-label', 'Đóng');
        close.addEventListener('click', closePicker);
        head.append(close);
        const input = element('input', undefined, 'compare-picker-input');
        input.type = 'search';
        input.placeholder = 'Nhập tên sản phẩm, thương hiệu…';
        input.setAttribute('aria-label', 'Tìm sản phẩm để so sánh');
        const results = element('ul', undefined, 'compare-picker-results');
        results.setAttribute('aria-live', 'polite');
        box.append(head, input, results);
        picker.append(box);
        picker.addEventListener('click', event => {
            if (event.target === picker) closePicker();
        });
        picker.addEventListener('keydown', event => {
            if (event.key === 'Escape') closePicker();
        });
        document.body.append(picker);
        input.focus();

        let request = 0;
        async function search() {
            const current = ++request;
            const query = new URLSearchParams({q: input.value.trim(), category, size: '8'});
            try {
                const found = await api.request('/api/v1/products?' + query);
                if (current !== request || !picker) return;
                results.replaceChildren();
                if (!found.items.length) results.append(element('li', 'Không tìm thấy sản phẩm phù hợp.', 'muted'));
                for (const product of found.items) results.append(resultRow(product));
            } catch (error) {
                if (current === request) results.replaceChildren(element('li', error.message, 'muted'));
            }
        }
        function resultRow(product) {
            const li = element('li', undefined, 'compare-picker-item');
            const text = element('span', undefined, 'compare-picker-text');
            text.append(element('strong', product.name), element('span', api.money(product.bestOffer?.price), 'muted'));
            const button = element('button', has(product.id) ? 'Đã chọn' : 'Thêm', 'button button-small');
            button.type = 'button';
            button.disabled = has(product.id);
            button.addEventListener('click', () => {
                const added = add({
                    id: product.id,
                    name: product.name,
                    image: product.imageUrl || null,
                    category: product.topCategoryId || null,
                    categoryName: product.topCategoryName || null,
                });
                if (!added) return;
                closePicker();
                if (page) api.navigate(link(selected));
                else sync();
            });
            li.append(thumbnail(product.imageUrl), text, button);
            return li;
        }
        input.addEventListener('input', () => {
            clearTimeout(searchTimer);
            searchTimer = setTimeout(search, 250);
        });
        search();
    }

    document.addEventListener('change', event => {
        const control = event.target.closest?.('input[data-compare]');
        if (control) toggle(control);
    });
    document.addEventListener('click', event => {
        const control = event.target.closest?.('button[data-compare]');
        if (control) toggle(control);
        if (event.target.closest?.('[data-compare-open]')) openPicker();
    });

    /** Trang /compare: danh sách chọn lấy theo các cột đang hiện, đánh dấu giá thấp nhất và nhóm không khác nhau. */
    function setupComparePage() {
        const columns = [...page.querySelectorAll('[data-compare-column]')];
        if (columns.length) {
            selected = columns.map(column => itemOf(column.dataset, column.dataset.compareColumn));
            write(selected);
        }
        page.addEventListener('click', event => {
            const button = event.target.closest('[data-compare-remove]');
            if (!button) return;
            remove(button.dataset.compareRemove);
            api.navigate(selected.length ? link(selected) : '/compare');
        });
        const table = page.querySelector('[data-compare-table]');
        for (const section of page.querySelectorAll('tr.compare-section')) {
            const rows = [];
            for (let row = section.nextElementSibling; row && !row.classList.contains('compare-section');) {
                rows.push(row);
                row = row.nextElementSibling;
            }
            const same = rows.length > 0 && rows.every(row => row.classList.contains('is-same'));
            section.classList.toggle('no-differences', same);
        }
        page.querySelector('[data-diff-toggle]')?.addEventListener('change', event => {
            table?.classList.toggle('only-differences', event.target.checked);
        });
        const prices = [...page.querySelectorAll('td[data-price]')].filter(td => td.dataset.price);
        const lowest = Math.min(...prices.map(td => Number(td.dataset.price)));
        if (prices.length > 1) {
            prices.filter(td => Number(td.dataset.price) === lowest).forEach(td => td.classList.add('is-best'));
        }
    }

    if (page) setupComparePage();
    sync();
})();
