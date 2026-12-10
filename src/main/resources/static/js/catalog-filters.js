'use strict';
// Thanh bộ lọc trên trang danh sách sản phẩm: menu thả xuống, đếm lựa chọn, dính dưới header khi cuộn.
(() => {
    const form = document.getElementById('catalog-filters');
    if (!form) return;
    form.classList.add('is-enhanced');
    const header = document.querySelector('.site-header');
    const pops = [...form.querySelectorAll('[data-filter-pop]')];

    // Thanh lọc dính ngay dưới header; header đổi chiều cao theo bề ngang nên đo lại khi đổi kích thước.
    function measureHeader() {
        document.documentElement.style.setProperty('--header-h', (header?.offsetHeight || 0) + 'px');
    }
    measureHeader();
    if (header && 'ResizeObserver' in window) new ResizeObserver(measureHeader).observe(header);
    function markStuck() {
        const top = parseFloat(getComputedStyle(form).top) || 0;
        form.classList.toggle('is-stuck', form.getBoundingClientRect().top <= top + 1 && window.scrollY > 0);
    }
    window.addEventListener('scroll', markStuck, {passive: true});
    markStuck();

    // Chip hiện giá trị đang chọn, ví dụ "RAM: 16 GB".
    function optionText(input) {
        const label = input.closest('label');
        return (label?.querySelector('[data-option-label]') || label)?.textContent.trim() || input.value;
    }
    for (const pop of pops) {
        const value = pop.querySelector('.chip-value');
        if (!value || pop.querySelector('[name=sort]')) continue;
        if (pop.hasAttribute('data-price')) {
            const [min, max] = ['minPrice', 'maxPrice'].map(name => form.elements[name].value);
            const short = v => (Number(v) >= 1e6 ? Number(v) / 1e6 + ' tr' : Number(v).toLocaleString('vi-VN'));
            value.textContent =
                min && max ? short(min) + '–' + short(max) : min ? 'từ ' + short(min) : max ? 'đến ' + short(max) : '';
            continue;
        }
        const checked = pop.querySelector('input[type=radio]:checked');
        value.textContent = checked && checked.value ? optionText(checked) : '';
    }

    // Mỗi lần chỉ mở một khung; bấm ra ngoài hoặc Esc thì đóng.
    function closeAll(except) {
        for (const pop of pops) if (pop !== except) pop.open = false;
    }
    for (const pop of pops) {
        pop.addEventListener('toggle', () => {
            if (!pop.open) return;
            closeAll(pop);
            // Số chip thay đổi theo danh mục nên chip có thể nằm sát mép phải: khi đó mở khung về bên trái.
            const box = pop.querySelector('.filter-pop');
            box?.classList.remove('is-flipped');
            if (box && box.getBoundingClientRect().right > document.documentElement.clientWidth - 8) {
                box.classList.add('is-flipped');
            }
            const first = pop.querySelector('input:checked, input:not([type=radio]), select');
            if (first && !matchMedia('(hover: none)').matches) first.focus({preventScroll: true});
        });
    }
    // Bấm vào lớp nền mờ (trên mobile) là bấm vào chính thẻ details, cũng tính là bấm ra ngoài.
    document.addEventListener('click', event => {
        const inside = event.target.closest('[data-filter-pop]');
        closeAll(inside && event.target !== inside ? inside : null);
    });
    document.addEventListener('keydown', event => {
        if (event.key !== 'Escape') return;
        const open = pops.find(pop => pop.open);
        if (!open) return;
        open.open = false;
        open.querySelector('summary').focus();
    });

    form.addEventListener('change', event => {
        // Mỗi danh mục có bộ lọc riêng: đổi danh mục thì bỏ lựa chọn cũ, chỉ giữ từ khóa, giá, còn hàng.
        if (event.target.name === 'category') {
            for (const input of form.querySelectorAll('[data-facet] input')) input.disabled = true;
        }
        if (event.target.matches('[data-auto-submit]')) form.requestSubmit();
    });
    form.addEventListener('click', event => {
        const preset = event.target.closest('[data-price-range]');
        if (!preset) return;
        const [min, max] = preset.dataset.priceRange.split('-');
        form.elements.minPrice.value = min === '0' ? '' : min;
        form.elements.maxPrice.value = max;
        form.requestSubmit();
    });
    // Bỏ các ô trống khỏi đường dẫn cho gọn; quay lại trang (bfcache) thì bật lại.
    form.addEventListener('submit', () => {
        for (const field of form.elements) {
            if (field.name && !field.disabled && field.value === '' && field.type !== 'radio') field.disabled = true;
            if (field.type === 'radio' && field.checked && field.value === '') field.disabled = true;
        }
    });
    window.addEventListener('pageshow', () => {
        for (const field of form.elements) field.disabled = false;
    });
})();
