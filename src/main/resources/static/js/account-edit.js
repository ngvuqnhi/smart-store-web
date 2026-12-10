'use strict';
// Các trang đổi thông tin tài khoản: email, số điện thoại, mật khẩu và xác thực nốt email hoặc số điện thoại.
(async () => {
    const api = window.storeApi;
    const forms = window.storeForms;
    const {FieldError} = forms;

    function requireCurrentPassword(form, data) {
        if (!data.get('currentPassword')) {
            throw new FieldError(form.elements.currentPassword, 'Nhập mật khẩu hiện tại.');
        }
    }

    /**
     * Đổi email hoặc số điện thoại: bước một gửi giá trị mới kèm mật khẩu hiện tại, server gửi mã tới địa chỉ mới;
     * bước hai nhập mã để hoàn tất.
     */
    function twoStepChange(field, check) {
        const confirmForm = document.getElementById(field + '-confirm-form');
        if (!confirmForm) return;
        const path = '/api/v1/me/' + field;
        forms.handle(field + '-form', async (form, data) => {
            check(form.elements[field]);
            requireCurrentPassword(form, data);
            const sent = await api.request(path, {
                method: 'PUT',
                body: {[field]: data.get(field), currentPassword: data.get('currentPassword')},
            });
            form.elements.currentPassword.value = '';
            api.formStatus(form, '', null);
            confirmForm.hidden = false;
            forms.showRevealedCode(confirmForm.querySelector('[data-code-note]'), sent);
            api.formStatus(confirmForm, 'Đã gửi mã tới ' + sent.target + '. Nhập mã để hoàn tất.', 'success');
            confirmForm.elements.code.focus();
        });
        forms.handle(field + '-confirm-form', async (form, data) => {
            forms.checkCode(form.elements.code);
            await api.request(path + '/confirm', {method: 'POST', body: {code: forms.code(data)}});
            api.navigate('/profile?changed=' + field);
        });
    }

    function setupPassword() {
        forms.handle('password-form', async (form, data) => {
            requireCurrentPassword(form, data);
            forms.checkNewPassword(form.elements.newPassword, form.elements.confirmPassword);
            await api.request('/api/v1/me/password', {
                method: 'PUT',
                body: {
                    currentPassword: data.get('currentPassword'),
                    newPassword: data.get('newPassword'),
                    confirmPassword: data.get('confirmPassword'),
                },
            });
            api.navigate('/profile?changed=password');
        });
    }

    /** Xác thực nốt kênh chưa xác thực (?channel=SMS hoặc mặc định email). */
    function setupContactVerify(user) {
        const verify = document.getElementById('contact-verify-form');
        if (!verify) return;
        const channel = new URLSearchParams(location.search).get('channel') === 'SMS' ? 'SMS' : 'EMAIL';
        const email = channel === 'EMAIL';
        const state = verify.querySelector('[data-state]');
        const title = document.querySelector('[data-edit-title]');
        if (title) title.textContent = email ? 'Xác thực email' : 'Xác thực số điện thoại';
        if (!email && !user.phone) {
            state.textContent = 'Tài khoản chưa có số điện thoại. Thêm số ở trang cá nhân.';
            return;
        }
        if (email ? user.emailVerified : user.phoneVerified) {
            state.textContent = (email ? 'Email ' + user.email : 'Số ' + user.phone) + ' đã được xác thực.';
            return;
        }
        verify.dataset.channel = channel;
        state.textContent = email
            ? 'Gửi mã 6 chữ số tới ' + user.email + ' để xác thực, sau này lấy lại mật khẩu qua email được.'
            : 'Gửi mã 6 chữ số qua SMS tới ' + user.phone + ' để xác thực, sau này lấy lại mật khẩu bằng SMS được.';
        const button = verify.querySelector('[data-resend]');
        button.hidden = false;
        button.textContent = email ? 'Gửi mã tới email' : 'Gửi mã SMS';
        const sending = forms.codeForm(
            verify,
            '/api/v1/me/verification/send',
            'profile-verify-' + user.id + ':' + channel,
        );
        forms.handle('contact-verify-form', async (form, data) => {
            forms.checkCode(form.elements.code);
            await api.request('/api/v1/me/verification/confirm', {
                method: 'POST',
                body: {channel, code: forms.code(data)},
            });
            sending.done();
            api.navigate('/profile?changed=verified-' + channel.toLowerCase());
        });
    }

    try {
        await api.ready;
        const user = api.state.user;
        if (!user) return;
        twoStepChange('email', forms.checkEmail);
        twoStepChange('phone', forms.checkPhone);
        const phoneTitle = document.getElementById('phone-form') && document.querySelector('[data-edit-title]');
        if (phoneTitle && !user.phone) phoneTitle.textContent = 'Thêm số điện thoại';
        setupPassword();
        setupContactVerify(user);
    } catch (error) {
        window.storeToast?.(error.message);
    }
})();
