'use strict';
(() => {
    const state = {user: null, csrf: null};
    async function request(path, options = {}) {
        const headers = new Headers(options.headers || {});
        const method = options.method || 'GET';
        let body = options.body;
        if (body !== undefined && !(body instanceof URLSearchParams)) {
            headers.set('Content-Type', 'application/json');
            body = JSON.stringify(body);
        }
        if (!['GET', 'HEAD'].includes(method) && state.csrf) headers.set(state.csrf.headerName, state.csrf.token);
        const response = await fetch(path, {...options, method, headers, body, credentials: 'same-origin'});
        const data = response.status === 204 ? null : await response.json().catch(() => null);
        if (!response.ok) {
            const error = new Error(
                data?.message ||
                    (response.status === 403
                        ? 'Không có quyền hoặc phiên đã hết hạn. Hãy tải lại trang.'
                        : 'Không thể thực hiện yêu cầu.'),
            );
            error.status = response.status;
            // Nội dung lỗi (ví dụ verificationRequired khi đăng nhập tài khoản chưa xác thực).
            error.data = data;
            throw error;
        }
        return data;
    }
    function money(value) {
        if (value == null) return 'Chưa có giá';
        // Nhận mọi số chữ số lẻ ("1690000.0000"); số 0 cuối bỏ đi, giữ tối đa 2 chữ số lẻ.
        const match = String(value).match(/^(-?\d+)(?:\.(\d+))?$/);
        if (!match) return 'Giá không hợp lệ';
        const fraction = (match[2] || '').slice(0, 2).replace(/0+$/, '');
        return BigInt(match[1]).toLocaleString('vi-VN') + (fraction ? ',' + fraction : '') + ' ₫';
    }
    function element(tag, text, className) {
        const node = document.createElement(tag);
        if (text !== undefined) node.textContent = text;
        if (className) node.className = className;
        return node;
    }
    const ready = (async () => {
        state.csrf = await request('/api/v1/auth/csrf');
        try {
            state.user = await request('/api/v1/me');
        } catch (error) {
            if (error.status !== 401) throw error;
        }
        // Tài khoản quản trị chỉ xem cửa hàng; CSS dựa vào class này để ẩn giỏ hàng, trợ lý, nút thêm vào giỏ.
        document.documentElement.classList.toggle('is-admin', isAdmin());
        // Khảo sát sở thích bắt buộc một lần: khách hàng chưa làm được đưa tới trang khảo sát từ bất kỳ trang nào.
        const surveyPending = state.user?.role === 'CUSTOMER' && state.user.explicitProfileCompleted === false;
        if (surveyPending && location.pathname !== '/onboarding') window.storeApi.navigate('/onboarding');
        return state;
    })();
    ready.catch(error => window.storeToast?.(error.message));
    function isAdmin() {
        return state.user?.role === 'ADMIN';
    }
    // Chuyển trang qua một hàm riêng để test thay được (jsdom không hỗ trợ điều hướng thật).
    const navigate = url => window.location.assign(url);
    // Trang sau khi đăng nhập hoặc xác thực xong: quản trị viên vào trang quản trị; khách hàng chưa làm khảo sát sở thích vào
    // trang khảo sát, còn lại vào trang cá nhân.
    const landing = result =>
        result?.role === 'ADMIN' ? '/admin' : result?.explicitProfileCompleted === false ? '/onboarding' : '/profile';
    window.storeApi = {state, request, money, element, ready, isAdmin, navigate, landing};
})();
