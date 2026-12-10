'use strict';
// Giao diện chung: menu di động, trạng thái nút tài khoản trên header, thông báo nhỏ, ảnh sản phẩm, hộp thoại.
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
    // Đã đăng nhập: nút header thành "Tài khoản", ẩn các link chỉ dành cho khách; link quản trị chỉ cho admin.
    window.storeApi?.ready
        .then(({user}) => {
            const loginLink = document.querySelector('.login-link');
            if (user && loginLink) {
                loginLink.href = '/profile';
                loginLink.textContent = 'Tài khoản';
            }
            if (user) for (const link of document.querySelectorAll('[data-guest-only]')) link.hidden = true;
            const adminLink = document.querySelector('.admin-link');
            if (adminLink) adminLink.hidden = user?.role !== 'ADMIN';
        })
        .catch(() => {});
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
    document.addEventListener(
        'error',
        event => {
            if (!(event.target instanceof HTMLImageElement)) return;
            if (event.target.classList.contains('product-photo')) event.target.hidden = true;
            const thumb = event.target.closest('.gallery-thumb');
            if (thumb) thumb.hidden = true;
        },
        true,
    );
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
    document.addEventListener('click', event => {
        const opener = event.target.closest('[data-dialog-open]');
        if (opener) {
            const dialog = document.getElementById(opener.dataset.dialogOpen);
            if (dialog instanceof HTMLDialogElement && !dialog.open) dialog.showModal();
            return;
        }
        if (event.target.closest('[data-dialog-close]')) event.target.closest('dialog')?.close();
        else if (event.target instanceof HTMLDialogElement && event.target.open) event.target.close();
    });
})();
