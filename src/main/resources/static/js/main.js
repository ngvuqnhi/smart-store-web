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
})();
