'use strict';
(() => {
    const toggle = document.querySelector('.menu-toggle');
    const navigation = document.getElementById('navigation');
    function closeMenu() {
        navigation?.classList.remove('is-open');
        toggle?.setAttribute('aria-expanded', 'false');
    }
    toggle?.addEventListener('click', () => {
        const open = toggle.getAttribute('aria-expanded') !== 'true';
        toggle.setAttribute('aria-expanded', String(open));
        navigation?.classList.toggle('is-open', open);
    });
    document.addEventListener('keydown', event => {
        if (event.key === 'Escape' && toggle?.getAttribute('aria-expanded') === 'true') {
            closeMenu();
            toggle.focus();
        }
    });
    document.addEventListener('click', event => {
        if (!event.target.closest('.header-inner')) closeMenu();
    });
    let toastTimer;
    window.storeToast = message => {
        const toast = document.getElementById('toast');
        if (!toast) return;
        clearTimeout(toastTimer);
        toast.textContent = message;
        toast.hidden = false;
        toastTimer = setTimeout(() => {
            toast.hidden = true;
        }, 3500);
    };
    // Ảnh crawl từ nhà bán có thể hỏng hoặc bị chặn: ẩn ảnh để icon danh mục nằm bên dưới hiện ra.
    // Sự kiện error của ảnh không nổi bọt nên phải nghe ở pha capture.
    document.addEventListener(
        'error',
        event => {
            if (!(event.target instanceof HTMLImageElement)) return;
            if (event.target.classList.contains('product-photo')) event.target.hidden = true;
            // Ảnh nhỏ hỏng thì ẩn cả nút, để không còn ô ảnh vỡ trong bộ ảnh.
            const thumb = event.target.closest('.gallery-thumb');
            if (thumb) thumb.hidden = true;
        },
        true,
    );
    // Bộ ảnh ở trang chi tiết: bấm ảnh nhỏ để đổi ảnh lớn.
    document.addEventListener('click', event => {
        const thumb = event.target.closest('[data-gallery-src]');
        const main = document.querySelector('.detail-visual .product-photo');
        if (!thumb || !main) return;
        main.hidden = false;
        main.src = thumb.dataset.gallerySrc;
        for (const other of thumb.parentElement.querySelectorAll('[data-gallery-src]')) {
            other.setAttribute('aria-pressed', String(other === thumb));
        }
    });
})();
