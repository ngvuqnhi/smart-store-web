'use strict';
// Trang quản trị: ô số liệu, bảng tài khoản (đổi vai trò/khóa), bảng độ mới dữ liệu theo nhà bán.
(async () => {
    const api = window.storeApi;
    const roleLabels = {CUSTOMER: 'Khách hàng', ADMIN: 'Quản trị viên'};
    const statusLabels = {ACTIVE: 'Hoạt động', LOCKED: 'Đã khóa'};
    const number = value => Number(value).toLocaleString('vi-VN');
    function dateTime(iso) {
        const date = new Date(iso);
        return (
            date.toLocaleTimeString('vi-VN', {hour: '2-digit', minute: '2-digit'}) +
            ' · ' +
            date.toLocaleDateString('vi-VN')
        );
    }
    function ago(iso, now) {
        const minutes = Math.max(0, Math.round((now - new Date(iso).getTime()) / 60000));
        if (minutes < 60) return minutes + ' phút trước';
        const hours = Math.round(minutes / 60);
        if (hours < 24) return hours + ' giờ trước';
        return Math.round(hours / 24) + ' ngày trước';
    }
    // Trạng thái luôn đi kèm ký hiệu và chữ, không chỉ dựa vào màu.
    function freshness(iso, now) {
        if (!iso) return {level: 'none', icon: '–', text: 'Chưa có dữ liệu'};
        const hours = (now - new Date(iso).getTime()) / 3600000;
        if (hours <= 24) return {level: 'good', icon: '✓', text: 'Mới cập nhật'};
        if (hours <= 72) return {level: 'warning', icon: '!', text: 'Cần theo dõi'};
        return {level: 'critical', icon: '✕', text: 'Dữ liệu cũ'};
    }
    function badge({level, icon, text}) {
        const node = api.element('span', undefined, 'status-badge status-' + level);
        node.append(api.element('span', icon, 'status-icon'), api.element('span', text));
        node.firstChild.setAttribute('aria-hidden', 'true');
        return node;
    }
    function cell(content, className) {
        const td = api.element('td', undefined, className);
        td.append(content);
        return td;
    }

    function renderStats(host, dashboard) {
        const tiles = [
            {label: 'Sản phẩm trong catalog', value: dashboard.products, hint: 'Mọi tin đăng của các nhà bán'},
            {label: 'Tài khoản', value: dashboard.users, hint: 'Khách hàng và quản trị viên'},
            {label: 'Yêu cầu đề xuất', value: dashboard.requests, hint: 'Đã lưu kèm kết quả'},
            {label: 'Sự kiện hành vi', value: dashboard.events, hint: 'Ghi nhận từ trình duyệt'},
            {
                label: 'Sự kiện chưa gửi DE',
                value: dashboard.pendingEvents,
                hint: 'Chờ đồng bộ sang Data Engineering',
                status: dashboard.pendingEvents > 0 ? {level: 'warning', icon: '!', text: 'Chưa đồng bộ'} : null,
            },
        ];
        host.replaceChildren(
            ...tiles.map(tile => {
                const node = api.element('div', undefined, 'panel stat-tile');
                node.append(
                    api.element('p', tile.label, 'stat-label'),
                    api.element('p', number(tile.value), 'stat-value'),
                    api.element('p', tile.hint, 'stat-hint'),
                );
                if (tile.status) node.append(badge(tile.status));
                return node;
            }),
        );
    }

    function select(options, value, label) {
        const node = api.element('select');
        node.setAttribute('aria-label', label);
        for (const [key, text] of Object.entries(options)) {
            const option = api.element('option', text);
            option.value = key;
            node.append(option);
        }
        node.value = value;
        return node;
    }

    function userRow(user, currentId) {
        const self = user.id === currentId;
        const tr = api.element('tr');
        const who = api.element('div', undefined, 'admin-user');
        const email = api.element('span', user.email, 'admin-user-email');
        if (self) email.append(api.element('span', 'Bạn', 'self-badge'));
        who.append(email, api.element('span', user.full_name || 'Chưa có họ tên', 'muted admin-user-name'));
        const role = select(roleLabels, user.role, 'Vai trò của ' + user.email);
        const status = select(statusLabels, user.status, 'Trạng thái của ' + user.email);
        const save = api.element('button', 'Lưu', 'button button-small');
        save.type = 'button';
        // Giá trị đã lưu trên server; nút Lưu chỉ bật khi có thay đổi so với giá trị này.
        let saved = {role: user.role, status: user.status};
        const changed = () => role.value !== saved.role || status.value !== saved.status;
        const refresh = () => {
            save.disabled = self || !changed();
            tr.classList.toggle('is-changed', changed());
        };
        role.addEventListener('change', refresh);
        status.addEventListener('change', refresh);
        save.addEventListener('click', async () => {
            save.disabled = true;
            try {
                const result = await api.request('/api/v1/admin/users/' + user.id, {
                    method: 'PATCH',
                    body: {role: role.value, status: status.value},
                });
                saved = {role: result.role, status: result.status};
                window.storeToast?.(
                    'Đã lưu: ' + user.email + ' · ' + roleLabels[saved.role] + ' · ' + statusLabels[saved.status],
                );
            } catch (error) {
                // Server từ chối (ví dụ khóa admin cuối cùng): trả lựa chọn về giá trị đang có hiệu lực.
                role.value = saved.role;
                status.value = saved.status;
                window.storeToast?.(error.message);
            }
            refresh();
        });
        if (self) {
            role.disabled = true;
            status.disabled = true;
            save.title = 'Không thể tự khóa hoặc hạ quyền tài khoản đang dùng';
        }
        refresh();
        tr.append(
            cell(who),
            cell(new Date(user.created_at).toLocaleDateString('vi-VN'), 'muted'),
            cell(role),
            cell(status),
            cell(save, 'admin-actions'),
        );
        return tr;
    }

    function catalogRow(source, now) {
        const tr = api.element('tr');
        const crawled = api.element('div');
        if (source.last_crawled_at) {
            crawled.append(
                api.element('span', dateTime(source.last_crawled_at)),
                api.element('span', ago(source.last_crawled_at, now), 'muted admin-ago'),
            );
        } else {
            crawled.append(api.element('span', 'Chưa crawl', 'muted'));
        }
        tr.append(
            cell(api.element('strong', source.name)),
            cell(number(source.offers), 'numeric'),
            cell(crawled),
            cell(badge(freshness(source.last_crawled_at, now))),
        );
        return tr;
    }

    function emptyRow(host, columns, text) {
        const td = api.element('td', text, 'muted');
        td.colSpan = columns;
        const tr = api.element('tr');
        tr.append(td);
        host.append(tr);
    }

    try {
        await api.ready;
        const stats = document.getElementById('admin-stats');
        if (!stats) return;
        const [dashboard, users, sources] = await Promise.all([
            api.request('/api/v1/admin/dashboard'),
            api.request('/api/v1/admin/users'),
            api.request('/api/v1/admin/catalog-status'),
        ]);
        const now = Date.now();
        renderStats(stats, dashboard);
        const userHost = document.getElementById('admin-users');
        userHost.replaceChildren(...users.map(user => userRow(user, api.state.user?.id)));
        if (!users.length) emptyRow(userHost, 5, 'Chưa có tài khoản.');
        const catalogHost = document.getElementById('admin-catalog');
        catalogHost.replaceChildren(...sources.map(source => catalogRow(source, now)));
        if (!sources.length) emptyRow(catalogHost, 4, 'Chưa có nhà bán nào.');
        document.getElementById('admin-updated').textContent = 'Số liệu lúc ' + dateTime(new Date(now).toISOString());
    } catch (error) {
        window.storeToast?.(error.message);
    }
})();
