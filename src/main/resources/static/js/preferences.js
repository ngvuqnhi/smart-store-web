'use strict';
// Khảo sát sở thích (4 câu, chọn thẻ): trang /onboarding (bắt buộc một lần sau khi tạo tài khoản), trang sửa
// /profile/preferences và phần tóm tắt ở trang cá nhân.
(async () => {
    const api = window.storeApi;
    const SVG_NS = 'http://www.w3.org/2000/svg';
    try {
        await api.ready;
        if (api.state.user?.role !== 'CUSTOMER') return;
        const summary = document.getElementById('preferences-summary');
        if (summary) await showSummary(summary);
        const form = document.getElementById('preferences-form');
        if (form) await setupSurvey(form);
    } catch (error) {
        window.storeToast?.(error.message);
    }

    function row(label, value) {
        const line = api.element('div', undefined, 'account-row');
        line.append(api.element('span', label, 'account-label'), api.element('span', value, 'account-value'));
        return line;
    }

    function names(choices, empty) {
        return choices.length ? choices.map(choice => choice.label).join(', ') : empty;
    }

    async function showSummary(section) {
        const profile = await api.request('/api/v1/me/explicit-profile');
        const rows = section.querySelector('[data-preferences-rows]');
        const edit = section.querySelector('[data-preferences-edit]');
        rows.replaceChildren();
        if (!profile.completed) {
            rows.append(api.element('p', 'Bạn chưa làm khảo sát sở thích.', 'muted'));
            edit.textContent = 'Làm khảo sát';
            edit.href = '/onboarding';
        } else {
            const domains = profile.domains.map(d => d.label + (d.priority === 1 ? ' (chính)' : '')).join(', ');
            rows.append(
                row('Lĩnh vực', domains),
                row('Danh mục', names(profile.preferred_categories, 'Không ưu tiên')),
                row('Thương hiệu', names(profile.preferred_brands, 'Không ưu tiên')),
                row('Ngân sách', profile.budget_band?.label || 'Chưa chọn'),
            );
        }
        section.hidden = false;
    }

    async function setupSurvey(form) {
        const onboarding = document.querySelector('[data-preferences-mode]')?.dataset.preferencesMode === 'onboarding';
        const [options, current] = await Promise.all([
            api.request('/api/v1/me/explicit-profile/options'),
            api.request('/api/v1/me/explicit-profile'),
        ]);
        // Đã làm khảo sát rồi thì trang bắt buộc không cần nữa: sửa câu trả lời ở trang riêng.
        if (onboarding && current.completed) {
            api.navigate('/profile/preferences');
            return;
        }
        const limits = options.limits;
        const questions = {
            domains: {options: options.domains, max: limits.max_domains, noun: 'lĩnh vực'},
            preferred_categories: {options: options.categories, max: limits.max_categories, noun: 'danh mục'},
            preferred_brands: {options: options.brands, max: limits.max_brands, noun: 'thương hiệu'},
            budget_band: {options: options.budget_bands, max: 1, noun: 'khoảng ngân sách'},
        };
        const saved = {
            domains: current.domains,
            preferred_categories: current.preferred_categories,
            preferred_brands: current.preferred_brands,
            budget_band: current.budget_band ? [current.budget_band] : [],
        };
        const selected = {};
        for (const [field, question] of Object.entries(questions)) {
            selected[field] = saved[field].map(choice => choice.code);
            // Lựa chọn cũ không còn trong danh sách gợi ý (thương hiệu ít sản phẩm, danh mục đã đổi) vẫn hiện để bỏ chọn.
            const shown = new Set(question.options.map(option => option.code));
            const missing = saved[field].filter(choice => !shown.has(choice.code));
            question.options = [
                ...missing.map(choice => ({code: choice.code, label: choice.label})),
                ...question.options,
            ];
        }
        const status = form.querySelector('.form-status');
        function setStatus(text, kind) {
            status.textContent = text;
            status.classList.toggle('is-error', kind === 'error');
            status.classList.toggle('is-success', kind === 'success');
            status.setAttribute('role', kind === 'error' ? 'alert' : 'status');
        }
        function meta(field, option) {
            if (option.description) return option.description;
            if (field === 'budget_band') return '';
            return option.product_count ? option.product_count.toLocaleString('vi-VN') + ' sản phẩm' : '';
        }
        function tile(field, option) {
            const button = api.element('button', undefined, 'choice-tile');
            button.type = 'button';
            button.dataset.code = option.code;
            button.setAttribute('aria-pressed', 'false');
            if (option.icon) {
                const icon = document.createElementNS(SVG_NS, 'svg');
                icon.setAttribute('class', 'icon choice-icon');
                icon.setAttribute('aria-hidden', 'true');
                const use = document.createElementNS(SVG_NS, 'use');
                use.setAttribute('href', '/images/icons.svg#' + option.icon);
                icon.append(use);
                button.append(icon);
            }
            button.append(api.element('span', option.label, 'choice-label'));
            const detail = meta(field, option);
            if (detail) button.append(api.element('span', detail, 'choice-meta'));
            button.append(api.element('span', '', 'choice-badge'));
            button.addEventListener('click', () => toggle(field, option.code));
            return button;
        }
        function toggle(field, code) {
            const list = selected[field];
            const question = questions[field];
            const at = list.indexOf(code);
            if (at >= 0) list.splice(at, 1);
            else if (question.max === 1) list.splice(0, list.length, code);
            else if (list.length >= question.max) {
                setStatus(
                    'Chọn tối đa ' + question.max + ' ' + question.noun + '. Bỏ chọn một mục trước khi chọn thêm.',
                    'error',
                );
                return;
            } else list.push(code);
            setStatus('', '');
            render();
        }
        function render() {
            for (const [field, question] of Object.entries(questions)) {
                const section = form.querySelector('[data-question="' + field + '"]');
                const list = selected[field];
                for (const button of section.querySelectorAll('.choice-tile')) {
                    const at = list.indexOf(button.dataset.code);
                    button.setAttribute('aria-pressed', String(at >= 0));
                    let badge = '✓';
                    // Lĩnh vực chọn trước là chính, chọn sau là phụ: AI ưu tiên câu hỏi theo lĩnh vực chính.
                    if (field === 'domains' && at >= 0) badge = at === 0 ? 'Chính' : 'Phụ';
                    button.querySelector('.choice-badge').textContent = at >= 0 ? badge : '';
                }
                section.querySelector('[data-count]').textContent =
                    question.max === 1
                        ? list.length
                            ? 'Đã chọn'
                            : 'Chưa chọn'
                        : 'Đã chọn ' + list.length + '/' + question.max;
            }
        }
        for (const [field, question] of Object.entries(questions)) {
            const section = form.querySelector('[data-question="' + field + '"]');
            section.querySelector('[data-choices]').replaceChildren(...question.options.map(o => tile(field, o)));
            section.hidden = false;
        }
        form.querySelector('[data-loading]').remove();
        render();
        const submit = form.querySelector('[data-submit]');
        form.addEventListener('submit', async event => {
            event.preventDefault();
            if (!selected.domains.length) {
                setStatus('Chọn ít nhất 1 lĩnh vực ở câu 1.', 'error');
                return;
            }
            if (!selected.budget_band.length) {
                setStatus('Chọn một khoảng ngân sách ở câu 4 (có thể chọn "Chưa xác định").', 'error');
                return;
            }
            submit.disabled = true;
            try {
                await api.request('/api/v1/me/explicit-profile', {
                    method: 'PUT',
                    body: {
                        domains: selected.domains,
                        preferred_categories: selected.preferred_categories,
                        preferred_brands: selected.preferred_brands,
                        budget_band: selected.budget_band[0],
                    },
                });
                api.navigate('/profile?changed=preferences');
            } catch (error) {
                setStatus(error.message, 'error');
                submit.disabled = false;
            }
        });
    }
})();
