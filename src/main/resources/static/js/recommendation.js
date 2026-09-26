'use strict';
/* Hỗ trợ phía trình duyệt cho trang đề xuất: gợi ý ngân sách và sắp xếp lại danh sách đã render. */
(() => {
    const money = value => new Intl.NumberFormat('vi-VN').format(value) + ' ₫';

    // Trang nhập nhu cầu: các mức ngân sách gợi ý và nhãn đọc được cho ô số.
    const budgetInput = document.querySelector('.recommendation-form input[name="budget"]');
    if (budgetInput) {
        const presets = [5000000, 15000000, 25000000, 50000000];
        const group = document.createElement('div');
        group.className = 'budget-presets';
        const hint = document.createElement('p');
        hint.className = 'muted budget-hint';
        const showHint = () => {
            const value = Number(budgetInput.value);
            hint.textContent = Number.isFinite(value) && value > 0 ? 'Tương đương ' + money(value) : 'Nhập ngân sách tối đa của bạn.';
        };
        for (const preset of presets) {
            const button = document.createElement('button');
            button.type = 'button';
            button.className = 'button button-small';
            button.textContent = money(preset);
            button.addEventListener('click', () => { budgetInput.value = String(preset); showHint(); });
            group.append(button);
        }
        budgetInput.addEventListener('input', showHint);
        showHint();
        budgetInput.closest('label')?.after(group, hint);
    }

    // Trang kết quả: đổi thứ tự các thẻ đã có sẵn, không tải lại trang.
    const list = document.getElementById('rank-list');
    if (!list) return;
    const numbers = [...list.querySelectorAll('.rank-number')].map(node => node.textContent);
    document.querySelectorAll('[data-rank-sort]').forEach(button => {
        button.addEventListener('click', () => {
            const mode = button.dataset.rankSort;
            document.querySelectorAll('[data-rank-sort]').forEach(other => other.classList.toggle('is-active', other === button));
            const items = [...list.children];
            items.sort((a, b) => mode === 'price'
                ? Number(a.dataset.price) - Number(b.dataset.price)
                : Number(b.dataset.score) - Number(a.dataset.score));
            list.replaceChildren(...items);
            items.forEach((item, index) => {
                const label = item.querySelector('.rank-number');
                if (label) label.textContent = numbers[index] ?? String(index + 1);
            });
            window.storeToast?.(mode === 'price' ? 'Đã xếp theo giá thấp nhất.' : 'Đã xếp theo điểm phù hợp.');
        });
    });
})();
