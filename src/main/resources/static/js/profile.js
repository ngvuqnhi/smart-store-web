'use strict';
// Trang cá nhân: thông tin tài khoản, hồ sơ, đăng xuất. Lịch sử hoạt động nằm ở profile-history.js.
(async () => {
    const api = window.storeApi;
    const forms = window.storeForms;

    /** Thông báo một lần sau khi trang đổi thông tin quay về đây với ?changed=... */
    const CHANGED = {
        email: user => 'Đã đổi email. Lần đăng nhập sau dùng ' + user.email + '.',
        phone: user => 'Đã lưu số điện thoại ' + user.phone + '. Có thể dùng số này để đăng nhập và lấy lại mật khẩu.',
        password: () => 'Đã đổi mật khẩu. Lần đăng nhập sau dùng mật khẩu mới.',
        'verified-email': () => 'Đã xác thực email.',
        'verified-sms': () => 'Đã xác thực số điện thoại.',
        preferences: () => 'Đã lưu sở thích mua sắm. Trợ lý dùng câu trả lời mới từ lượt tư vấn tiếp theo.',
    };

    function showAccount(user) {
        const rows = document.getElementById('account-rows');
        if (!rows) return;
        const badge = (element, verified) => {
            element.textContent = verified ? 'Đã xác thực' : 'Chưa xác thực';
            element.classList.toggle('is-verified', verified);
        };
        rows.querySelector('[data-account-email]').textContent = user.email;
        badge(rows.querySelector('[data-email-badge]'), user.emailVerified);
        rows.querySelector('[data-email-verify]').hidden = user.emailVerified;
        rows.querySelector('[data-account-phone]').textContent = user.phone || 'Chưa có';
        const phoneBadge = rows.querySelector('[data-phone-badge]');
        phoneBadge.hidden = !user.phone;
        if (user.phone) badge(phoneBadge, user.phoneVerified);
        rows.querySelector('[data-phone-verify]').hidden = !user.phone || user.phoneVerified;
        const change = rows.querySelector('[data-phone-change]');
        change.textContent = user.phone ? 'Đổi' : 'Thêm số';
        change.setAttribute('aria-label', user.phone ? 'Đổi số điện thoại' : 'Thêm số điện thoại');
        const changed = new URLSearchParams(location.search).get('changed');
        if (Object.hasOwn(CHANGED, changed)) {
            api.formStatus(rows, CHANGED[changed](user), 'success');
            history.replaceState(null, '', location.pathname);
        }
    }

    /** Tài khoản quản trị chỉ xem cửa hàng: ẩn các mục mua sắm, chỉ đường tới trang quản trị. */
    function showAdminView(form) {
        form.elements.trackingOptOut.closest('label').hidden = true;
        form.querySelector('.profile-note')?.remove();
        for (const id of ['activity-list', 'recommendation-history', 'conversation-history']) {
            const section = document.getElementById(id)?.closest('section');
            if (section) section.hidden = true;
        }
        const note = api.element(
            'p',
            'Tài khoản quản trị chỉ dùng để xem cửa hàng. Quản lý tài khoản và dữ liệu tại ',
            'muted admin-profile-note',
        );
        const link = api.element('a', 'trang quản trị');
        link.href = '/admin';
        note.append(link, '.');
        form.querySelector('.profile-actions, button')?.before(note);
    }

    try {
        await api.ready;
        const form = document.getElementById('profile-form');
        const user = api.state.user;
        if (!form || !user) return;
        showAccount(user);
        form.elements.fullName.value = user.fullName || '';
        form.elements.trackingOptOut.checked = user.trackingOptOut;
        if (api.isAdmin()) showAdminView(form);
        forms.handle('profile-form', async (f, data) => {
            api.state.user = await api.request('/api/v1/me', {
                method: 'PATCH',
                body: {fullName: data.get('fullName'), trackingOptOut: f.elements.trackingOptOut.checked},
            });
            api.formStatus(f, 'Đã lưu hồ sơ.', 'success');
        });
        document.getElementById('logout-button').addEventListener('click', async () => {
            await api.request('/api/v1/auth/logout', {method: 'POST'});
            location.href = '/login';
        });
    } catch (error) {
        window.storeToast?.(error.message);
    }
})();
