'use strict';
/* Trợ lý minh họa: trả lời theo kịch bản sẵn có, không gọi mô hình AI hay API nào. */
(() => {
    const toggle = document.getElementById('chatbot-toggle');
    const panel = document.getElementById('chatbot-panel');
    const log = document.getElementById('chatbot-log');
    const form = document.getElementById('chatbot-form');
    const input = document.getElementById('chatbot-input');
    if (!toggle || !panel || !log || !form || !input) return;

    const normalize = value => value.normalize('NFD').replace(/\p{M}/gu, '').replace(/đ/g, 'd').toLowerCase();
    const replies = [
        {
            keywords: ['xin chao', 'hello', 'hi ', 'chao ban', 'hey'],
            text: 'Xin chào! Mình có thể giúp bạn tìm sản phẩm, so sánh nhà cung cấp hoặc lọc theo ngân sách.',
            link: {label: 'Khám phá sản phẩm', href: '/products'}
        },
        {
            keywords: ['laptop', 'may tinh', 'pc', 'man hinh', 'monitor', 'ram', 'ssd', 'cpu', 'gpu', 'may in', 'printer'],
            text: 'Bạn có thể lọc theo danh mục, khoảng giá và tình trạng còn hàng ngay trên trang sản phẩm.',
            link: {label: 'Mở danh mục sản phẩm', href: '/categories'}
        },
        {
            keywords: ['ngan sach', 'trieu', 'gia re', 'duoi', 'de xuat', 'goi y', 'phu hop'],
            text: 'Nhập danh mục và ngân sách tối đa, hệ thống sẽ lọc các chào bán còn hàng trong ngân sách đó.',
            link: {label: 'Mở trang đề xuất', href: '/recommendations'}
        },
        {
            keywords: ['so sanh', 'nha cung cap', 'supplier', 're nhat', 'gia tot'],
            text: 'Bảng so sánh xếp cùng một sản phẩm cạnh giá của cả ba nhà cung cấp, ô rẻ nhất còn hàng được đánh dấu.',
            link: {label: 'Mở bảng so sánh', href: '/suppliers/compare'}
        },
        {
            keywords: ['gio hang', 'gio nhu cau', 'cart', 'them vao gio'],
            text: 'Giỏ nhu cầu lưu ngay trên trình duyệt của bạn, tách theo từng chào bán. Thao tác này chưa tạo đơn hàng.',
            link: {label: 'Mở giỏ nhu cầu', href: '/cart'}
        },
        {
            keywords: ['diem ai', 'ai score', 'diem so', 'thuat toan', 'model', 'tinh diem'],
            text: 'Điểm AI trong bản trải nghiệm là dữ liệu gán sẵn để minh họa giao diện, chưa phải kết quả từ mô hình.'
        },
        {
            keywords: ['dang nhap', 'dang ky', 'tai khoan', 'mat khau', 'login'],
            text: 'Đăng nhập và đăng ký hiện là giao diện xem trước. Bạn vẫn dùng được giỏ nhu cầu mà không cần tài khoản.',
            link: {label: 'Xem trang đăng nhập', href: '/login'}
        },
        {
            keywords: ['thanh toan', 'dat hang', 'van chuyen', 'ship', 'hoa don', 'mua ngay'],
            text: 'Bản trải nghiệm chưa có thanh toán hay đặt hàng. Bạn có thể lưu lựa chọn vào giỏ nhu cầu để so sánh trước.'
        }
    ];
    const fallback = {
        text: 'Mình chưa hiểu câu hỏi này. Bạn thử hỏi về tìm sản phẩm, so sánh nhà cung cấp, ngân sách hoặc giỏ nhu cầu nhé.',
        link: {label: 'Khám phá sản phẩm', href: '/products'}
    };
    function answer(question) {
        const needle = normalize(question) + ' ';
        return replies.find(reply => reply.keywords.some(keyword => needle.includes(keyword))) || fallback;
    }
    function bubble(role, text, link) {
        const row = document.createElement('div');
        row.className = 'chatbot-message ' + role;
        const body = document.createElement('p');
        body.textContent = text;
        row.append(body);
        if (link) {
            const anchor = document.createElement('a');
            anchor.className = 'text-link';
            anchor.href = link.href;
            anchor.textContent = link.label + ' →';
            row.append(anchor);
        }
        log.append(row);
        log.scrollTop = log.scrollHeight;
    }
    function ask(question) {
        const trimmed = question.trim().slice(0, 200);
        if (!trimmed) return;
        bubble('from-user', trimmed);
        const reply = answer(trimmed);
        bubble('from-bot', reply.text, reply.link);
    }
    function setOpen(open) {
        panel.hidden = !open;
        toggle.setAttribute('aria-expanded', String(open));
        if (!open) return;
        if (log.children.length === 0) {
            bubble('from-bot', 'Chào bạn! Mình là trợ lý minh họa của Lakehouse Supplier AI. Chọn một câu hỏi nhanh hoặc nhập câu hỏi của bạn.');
        }
        window.storeTrack?.('chatbot_open');
        input.focus();
    }
    toggle.addEventListener('click', () => setOpen(panel.hidden));
    document.getElementById('chatbot-close')?.addEventListener('click', () => { setOpen(false); toggle.focus(); });
    document.addEventListener('keydown', event => {
        if (event.key === 'Escape' && !panel.hidden) { setOpen(false); toggle.focus(); }
    });
    document.getElementById('chatbot-quick')?.addEventListener('click', event => {
        const button = event.target.closest('[data-chat-prompt]');
        if (button) ask(button.dataset.chatPrompt);
    });
    form.addEventListener('submit', event => {
        event.preventDefault();
        ask(input.value);
        input.value = '';
    });
})();
