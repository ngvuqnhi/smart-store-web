'use strict';
// Trang đăng nhập, đăng ký, xác thực sau đăng ký và quên mật khẩu.
(async () => {
    const api = window.storeApi;
    const forms = window.storeForms;
    const {FieldError} = forms;

    function setupLogin() {
        const loginForm = document.getElementById('login-form');
        if (!loginForm) return;
        const params = new URLSearchParams(location.search);
        if (params.has('registered')) {
            api.formStatus(loginForm, 'Tạo tài khoản thành công. Hãy đăng nhập để tiếp tục.', 'success');
        }
        if (params.has('reset')) {
            api.formStatus(loginForm, 'Đã đặt lại mật khẩu. Hãy đăng nhập bằng mật khẩu mới.', 'success');
        }
        forms.handle('login-form', async (form, data) => {
            const identifier = form.elements.email;
            forms.required(identifier, 'Nhập email hoặc số điện thoại để tiếp tục.');
            forms.checkIdentifier(identifier);
            if (!data.get('password')) throw new FieldError(form.elements.password, 'Nhập mật khẩu để đăng nhập.');
            let result;
            try {
                result = await api.request('/api/v1/auth/login', {method: 'POST', body: new URLSearchParams(data)});
            } catch (error) {
                if (error.status === 403 && error.data?.verificationRequired) {
                    api.navigate(api.authUrl('/verify'));
                    return;
                }
                throw error;
            }
            api.navigate(api.landing(result));
        });
    }

    function setupRegister() {
        forms.handle('register-form', async (form, data) => {
            forms.checkEmail(form.elements.email);
            forms.checkPhone(form.elements.phone);
            forms.checkNewPassword(form.elements.password, form.elements.confirmation, 'Mật khẩu');
            await api.request('/api/v1/auth/register', {
                method: 'POST',
                body: {
                    email: data.get('email'),
                    phone: data.get('phone'),
                    password: data.get('password'),
                    fullName: data.get('fullName'),
                },
            });
            api.navigate(api.authUrl('/verify'));
        });
    }

    /** Sau đăng ký: xác thực một trong hai kênh (email hoặc SMS) là đăng nhập luôn. */
    async function setupVerify() {
        const steps = document.getElementById('verify-steps');
        if (!steps) return;
        let status;
        try {
            status = await api.request('/api/v1/auth/verification');
        } catch (error) {
            if (error.status !== 401) throw error;
            steps.hidden = true;
            document.getElementById('verify-missing').hidden = false;
            return;
        }
        for (const form of steps.querySelectorAll('form[data-channel]')) {
            const target = form.dataset.channel === 'EMAIL' ? status.email : status.phone || '';
            form.querySelector('[data-target]').textContent = target;
            const sending = forms.codeForm(
                form,
                '/api/v1/auth/verification/send',
                'verify-code-' + form.dataset.channel + ':' + target,
            );
            forms.handle(form.id, async (f, data) => {
                forms.checkCode(f.elements.code);
                const result = await api.request('/api/v1/auth/verification/confirm', {
                    method: 'POST',
                    body: {channel: f.dataset.channel, code: forms.code(data)},
                });
                sending.done();
                if (!result.authenticated) {
                    throw new Error('Đã xác thực nhưng tài khoản đang bị khóa. Hãy liên hệ quản trị viên.');
                }
                api.navigate(api.landing(result));
            });
        }
    }

    /** Hai bước: nhập email hoặc số điện thoại để nhận mã, rồi nhập mã và mật khẩu mới. */
    function setupForgotPassword() {
        const requestForm = document.getElementById('forgot-request-form');
        const resetForm = document.getElementById('forgot-reset-form');
        if (!requestForm || !resetForm) return;
        let identifier = '';
        async function requestCode() {
            const result = await api.request('/api/v1/auth/password-reset/request', {
                method: 'POST',
                body: {identifier},
            });
            resetForm.hidden = false;
            forms.showRevealedCode(resetForm.querySelector('[data-code-note]'), {
                target: identifier,
                revealedCode: result.revealedCode,
            });
            api.formStatus(requestForm, result.message, 'success');
            api.formStatus(resetForm, '', null);
            forms.cooldown(resetForm.querySelector('[data-resend]'), result.resendInSeconds || 60);
        }
        forms.handle('forgot-request-form', async form => {
            forms.checkIdentifier(form.elements.identifier);
            identifier = form.elements.identifier.value.trim();
            await requestCode();
            resetForm.elements.code.focus();
        });
        resetForm
            .querySelector('[data-resend]')
            .addEventListener('click', () =>
                requestCode().catch(error => api.formStatus(resetForm, error.message, 'error')),
            );
        forms.handle('forgot-reset-form', async (form, data) => {
            forms.checkCode(form.elements.code);
            forms.checkNewPassword(form.elements.newPassword, form.elements.confirmPassword);
            await api.request('/api/v1/auth/password-reset/confirm', {
                method: 'POST',
                body: {
                    identifier,
                    code: forms.code(data),
                    newPassword: data.get('newPassword'),
                    confirmPassword: data.get('confirmPassword'),
                },
            });
            api.navigate(api.authUrl('/login', {reset: 1}));
        });
    }

    try {
        await api.ready;
        setupLogin();
        setupRegister();
        setupForgotPassword();
        await setupVerify();
    } catch (error) {
        window.storeToast?.(error.message);
    }
})();
