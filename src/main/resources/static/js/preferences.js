'use strict';
// Khảo sát sở thích mua sắm (onboarding, sửa ở trang cá nhân) và phần tóm tắt câu trả lời.
(async () => {
    const api = window.storeApi;
    const TONES = 6;
    const FALLBACK_ICONS = {preferred_categories: 'store', budget_band: 'wallet'};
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
        if (onboarding && current.completed) {
            api.navigate(api.nextPath() || '/profile/preferences');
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
            const shown = new Set(question.options.map(option => option.code));
            const missing = saved[field].filter(choice => !shown.has(choice.code));
            question.options = [
                ...missing.map(choice => ({code: choice.code, label: choice.label})),
                ...question.options,
            ];
        }
        function meta(field, option) {
            if (option.description) return option.description;
            if (field === 'budget_band') return '';
            return option.product_count ? option.product_count.toLocaleString('vi-VN') + ' sản phẩm' : '';
        }
        // Ô màu phía trên chữ: icon của lựa chọn, thương hiệu thì chữ cái đầu; màu xoay vòng theo thứ tự.
        function visual(field, option, index) {
            const box = api.element('span', undefined, 'choice-visual tone-' + ((index % TONES) + 1));
            box.setAttribute('aria-hidden', 'true');
            const icon = option.icon || FALLBACK_ICONS[field];
            if (icon) box.append(api.icon(icon, 'icon choice-icon'));
            else box.append(api.element('span', (option.label || '?').trim().charAt(0).toUpperCase(), 'choice-letter'));
            return box;
        }
        function tile(field, option, index) {
            const button = api.element('button', undefined, 'choice-tile');
            button.type = 'button';
            button.dataset.code = option.code;
            button.setAttribute('aria-pressed', 'false');
            button.append(visual(field, option, index), api.element('span', option.label, 'choice-label'));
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
                api.formStatus(
                    form,
                    'Chọn tối đa ' + question.max + ' ' + question.noun + '. Bỏ chọn một mục trước khi chọn thêm.',
                    'error',
                );
                return;
            } else list.push(code);
            api.formStatus(form, '', '');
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
            section
                .querySelector('[data-choices]')
                .replaceChildren(...question.options.map((option, index) => tile(field, option, index)));
        }
        form.querySelector('[data-loading]').remove();
        render();

        // Mỗi lần một câu: thanh tiến trình, nút Quay lại/Tiếp tục. Trang sửa nhảy được tới câu bất kỳ và lưu lúc nào
        // cũng được; onboarding chỉ mở các câu đã tới.
        const fields = Object.keys(questions);
        const sections = fields.map(field => form.querySelector('[data-question="' + field + '"]'));
        const progress = form.querySelector('[data-progress]');
        const prev = form.querySelector('[data-prev]');
        const next = form.querySelector('[data-next]');
        const stepButtons = [...form.querySelectorAll('[data-step]')];
        const submit = form.querySelector('[data-submit]');
        // Trang sửa: Lưu là nút chính, Tiếp tục là nút phụ; onboarding thì ngược lại.
        next?.classList.toggle('button-primary', onboarding);
        let step = 0;
        let reached = onboarding ? 0 : fields.length - 1;
        function show(index, focus) {
            step = index;
            reached = Math.max(reached, index);
            sections.forEach((section, i) => {
                section.hidden = i !== index;
            });
            const last = index === fields.length - 1;
            if (progress) {
                progress.hidden = false;
                progress.querySelector('[data-progress-label]').textContent =
                    'Câu ' + (index + 1) + '/' + fields.length;
                progress.querySelector('[data-progress-hint]').textContent = last
                    ? 'Câu cuối'
                    : 'Còn ' + (fields.length - 1 - index) + ' câu';
                progress.querySelector('[data-progress-bar]').style.width = ((index + 1) / fields.length) * 100 + '%';
                progress.querySelector('[data-progress-track]').setAttribute('aria-valuenow', String(index + 1));
            }
            stepButtons.forEach((button, i) => {
                button.disabled = i > reached;
                button.classList.toggle('is-done', i <= reached && i !== index);
                if (i === index) button.setAttribute('aria-current', 'step');
                else button.removeAttribute('aria-current');
            });
            if (prev) prev.hidden = index === 0;
            if (next) next.hidden = last;
            submit.hidden = onboarding && !last;
            if (focus) {
                const heading = sections[index].querySelector('h2');
                heading?.setAttribute('tabindex', '-1');
                heading?.focus({preventScroll: true});
                form.scrollIntoView?.({block: 'start', behavior: 'smooth'});
            }
        }
        function canLeave(index) {
            if (fields[index] === 'domains' && !selected.domains.length) {
                api.formStatus(form, 'Chọn ít nhất 1 lĩnh vực để tiếp tục.', 'error');
                return false;
            }
            return true;
        }
        prev?.addEventListener('click', () => {
            api.formStatus(form, '', '');
            show(step - 1, true);
        });
        next?.addEventListener('click', () => {
            if (!canLeave(step)) return;
            api.formStatus(form, '', '');
            show(step + 1, true);
        });
        stepButtons.forEach((button, i) =>
            button.addEventListener('click', () => {
                if (i > step && !canLeave(step)) return;
                api.formStatus(form, '', '');
                show(i, true);
            }),
        );
        show(0, false);
        form.addEventListener('submit', async event => {
            event.preventDefault();
            if (!selected.domains.length) {
                show(0, true);
                api.formStatus(form, 'Chọn ít nhất 1 lĩnh vực ở câu 1.', 'error');
                return;
            }
            if (!selected.budget_band.length) {
                show(fields.length - 1, true);
                api.formStatus(form, 'Chọn một khoảng ngân sách ở câu 4 (có thể chọn "Chưa xác định").', 'error');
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
                api.navigate(onboarding ? api.nextPath() || '/' : '/profile?changed=preferences');
            } catch (error) {
                api.formStatus(form, error.message, 'error');
                submit.disabled = false;
            }
        });
    }
})();
