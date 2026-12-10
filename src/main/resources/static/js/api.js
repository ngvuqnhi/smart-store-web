'use strict';
// Nền chung cho mọi trang: gọi API kèm CSRF, người dùng hiện tại (storeApi.ready) và các hàm định dạng, tạo phần tử.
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
            error.data = data;
            throw error;
        }
        return data;
    }
    function money(value) {
        if (value == null) return 'Chưa có giá';
        const match = String(value).match(/^(-?\d+)(?:\.(\d+))?$/);
        if (!match) return 'Giá không hợp lệ';
        const fraction = (match[2] || '').slice(0, 2).replace(/0+$/, '');
        return BigInt(match[1]).toLocaleString('vi-VN') + (fraction ? ',' + fraction : '') + ' ₫';
    }
    const availabilityLabels = {
        IN_STOCK: 'Còn hàng',
        LOW_STOCK: 'Sắp hết hàng',
        OUT_OF_STOCK: 'Hết hàng',
        PRE_ORDER: 'Đặt trước',
        UNKNOWN: 'Chưa rõ tình trạng',
    };
    function availability(code) {
        return availabilityLabels[code];
    }
    /** Dòng trạng thái của form: kind 'error' được trình đọc màn hình đọc ngay, 'success' hoặc rỗng thì bình thường. */
    function formStatus(form, text, kind) {
        const status = form?.querySelector('.form-status');
        if (!status) return;
        status.textContent = text;
        status.classList.toggle('is-error', kind === 'error');
        status.classList.toggle('is-success', kind === 'success');
        status.setAttribute('role', kind === 'error' ? 'alert' : 'status');
    }
    /** Thời gian dạng "14:05 · 9/12/2026". */
    function dateTime(iso) {
        const date = new Date(iso);
        return (
            date.toLocaleTimeString('vi-VN', {hour: '2-digit', minute: '2-digit'}) +
            ' · ' +
            date.toLocaleDateString('vi-VN')
        );
    }
    /** Icon trong sprite /images/icons.svg. */
    function icon(name, className = 'icon') {
        const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
        svg.setAttribute('class', className);
        svg.setAttribute('aria-hidden', 'true');
        const use = document.createElementNS('http://www.w3.org/2000/svg', 'use');
        use.setAttribute('href', '/images/icons.svg#' + name);
        svg.append(use);
        return svg;
    }
    const productUrl = id => '/products/' + encodeURIComponent(id);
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
        document.documentElement.classList.toggle('is-admin', isAdmin());
        const surveyPending = state.user?.role === 'CUSTOMER' && state.user.explicitProfileCompleted === false;
        if (surveyPending && location.pathname !== '/onboarding') window.storeApi.navigate(authUrl('/onboarding'));
        return state;
    })();
    ready.catch(error => window.storeToast?.(error.message));
    function isAdmin() {
        return state.user?.role === 'ADMIN';
    }
    const navigate = url => window.location.assign(url);
    const AUTH_PAGE = /^\/(login|register|verify|forgot-password|onboarding)(\/|$)/;
    const CUSTOMER_PAGE = /^\/(favorites|cart|profile\/preferences)(\/|$)/;
    function safePath(value) {
        if (!value || !value.startsWith('/') || value.startsWith('//') || value.includes('\\')) return null;
        return AUTH_PAGE.test(value.split(/[?#]/)[0]) ? null : value;
    }
    function nextPath() {
        return safePath(new URLSearchParams(location.search).get('next'));
    }
    function authUrl(path, params = {}) {
        const query = new URLSearchParams(params);
        const back = AUTH_PAGE.test(location.pathname) ? nextPath() : safePath(location.pathname + location.search);
        if (back && back !== '/') query.set('next', back);
        const text = query.toString();
        return text ? path + '?' + text : path;
    }
    function landing(result) {
        const next = nextPath();
        if (result?.role === 'ADMIN') return next && !CUSTOMER_PAGE.test(next) ? next : '/admin';
        if (result?.explicitProfileCompleted === false) return authUrl('/onboarding');
        return next || '/';
    }
    for (const link of document.querySelectorAll('a[href="/login"], a[href="/register"]')) {
        link.setAttribute('href', authUrl(link.getAttribute('href')));
    }
    window.storeApi = {
        state,
        request,
        money,
        element,
        icon,
        dateTime,
        productUrl,
        formStatus,
        availability,
        ready,
        isAdmin,
        navigate,
        landing,
        nextPath,
        authUrl,
    };
})();
