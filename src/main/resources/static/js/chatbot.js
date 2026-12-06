'use strict';
(async () => {
    const api = window.storeApi;
    try {
        await api.ready;
        const panel = document.getElementById('chatbot-panel');
        const log = document.getElementById('chatbot-log');
        const toggle = document.getElementById('chatbot-toggle');
        const form = document.getElementById('chatbot-form');
        const input = document.getElementById('chatbot-input');
        if (!panel) return;
        if (api.isAdmin()) {
            toggle.hidden = true;
            return;
        }
        const newButton = document.getElementById('chatbot-new');
        let conversation = null;
        let fresh = false;
        if (newButton) newButton.hidden = !api.state.user;
        function render(messages) {
            log.replaceChildren();
            for (const message of messages) {
                const row = api.element(
                    'div',
                    (message.sender === 'USER' ? 'Bạn: ' : 'Trợ lý: ') + message.content,
                    'chatbot-message',
                );
                for (const product of message.products || []) {
                    const link = api.element('a', product.name);
                    link.href = '/products/' + encodeURIComponent(product.id);
                    row.append(api.element('br'), link);
                }
                log.append(row);
            }
            log.scrollTop = log.scrollHeight;
        }
        toggle.addEventListener('click', async () => {
            panel.hidden = !panel.hidden;
            toggle.setAttribute('aria-expanded', String(!panel.hidden));
            if (panel.hidden) return;
            if (!api.state.user) {
                log.replaceChildren(api.element('p', 'Đăng nhập để lưu và tiếp tục hội thoại.'));
                const link = api.element('a', 'Đăng nhập');
                link.href = api.authUrl('/login');
                log.append(link);
                return;
            }
            window.storeTrack?.('chatbot_open');
            try {
                if (!conversation && !fresh) {
                    const latest = (await api.request('/api/v1/conversations'))[0]?.id;
                    if (!fresh) conversation ||= latest;
                }
                if (conversation && !fresh) {
                    const requested = conversation;
                    const messages = await api.request('/api/v1/conversations/' + requested + '/messages');
                    if (!fresh && conversation === requested) render(messages);
                }
            } catch (error) {
                window.storeToast?.(error.message);
            }
            input.focus();
        });
        document.getElementById('chatbot-close').addEventListener('click', () => {
            panel.hidden = true;
            toggle.setAttribute('aria-expanded', 'false');
        });
        let sending = false;
        newButton?.addEventListener('click', () => {
            if (sending) return;
            conversation = null;
            fresh = true;
            log.replaceChildren(
                api.element('p', 'Cuộc trò chuyện mới. Bạn đang tìm sản phẩm gì?', 'chatbot-welcome muted'),
            );
            input.value = '';
            input.focus();
        });
        form.addEventListener('submit', async event => {
            event.preventDefault();
            if (!api.state.user) {
                api.navigate(api.authUrl('/login'));
                return;
            }
            const content = input.value.trim();
            if (!content || sending) return;
            sending = true;
            const button = form.querySelector('button');
            button.disabled = true;
            if (newButton) newButton.disabled = true;
            try {
                if (!conversation) {
                    const created = await api.request('/api/v1/conversations', {
                        method: 'POST',
                        body: {title: content.slice(0, 200)},
                    });
                    // eslint-disable-next-line require-atomic-updates
                    conversation = created.id;
                    fresh = false;
                }
                render(
                    await api.request('/api/v1/conversations/' + conversation + '/messages', {
                        method: 'POST',
                        body: {content},
                    }),
                );
                if (input.value.trim() === content) input.value = '';
            } catch (error) {
                window.storeToast?.(error.message);
            } finally {
                // eslint-disable-next-line require-atomic-updates
                sending = false;
                button.disabled = false;
                if (newButton) newButton.disabled = false;
            }
        });
        document.querySelectorAll('[data-chat-prompt]').forEach(button =>
            button.addEventListener('click', () => {
                input.value = button.dataset.chatPrompt;
                form.requestSubmit();
            }),
        );
        window.storeOpenConversation = async id => {
            conversation = id;
            fresh = false;
            panel.hidden = false;
            toggle.setAttribute('aria-expanded', 'true');
            const messages = await api.request('/api/v1/conversations/' + id + '/messages');
            if (!fresh && conversation === id) render(messages);
        };
    } catch (error) {
        window.storeToast?.(error.message);
    }
})();
