'use strict';
// Trợ lý mua sắm: khung chat ở góc màn hình, gửi câu hỏi và mở lại hội thoại đã lưu.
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
        const chat = window.storeChat;
        const {messageRow} = chat;
        // Câu hỏi gợi ý chỉ hiện khi hội thoại còn trống, để khung chat có chỗ cho câu trả lời dài.
        const quick = document.getElementById('chatbot-quick');
        function syncQuick() {
            if (quick) quick.hidden = Boolean(log.querySelector('.chatbot-message'));
            panel.classList.toggle('has-cards', Boolean(log.querySelector('.chatbot-cards')));
            document.dispatchEvent(new Event('favorites-refresh'));
        }
        // Câu hỏi đang chờ AI trả lời (thường dưới 2 phút). Giữ cả khi đóng/mở khung chat hay chuyển trang
        // (sessionStorage của tab): server vẫn xử lý và lưu câu trả lời dù trình duyệt không còn chờ.
        const PENDING_LIMIT = chat.PENDING_LIMIT;
        const POLL_MS = chat.pollMs();
        let pending = null;
        let pendingTimer = null;
        let watching = null;
        const pendingText = () =>
            'Trợ lý đang tìm sản phẩm… ' + Math.round((Date.now() - pending.started) / 1000) + ' giây';
        function drawPending() {
            log.querySelector('.chatbot-pending')?.remove();
            if (!pending || fresh || pending.conversation !== conversation) return;
            const row = api.element('div', pendingText(), 'chatbot-pending muted');
            row.setAttribute('role', 'status');
            log.append(row);
            log.scrollTop = log.scrollHeight;
        }
        function startPending(conversationId, started = Date.now()) {
            pending = {conversation: conversationId, started};
            chat.savePending(pending);
            clearInterval(pendingTimer);
            pendingTimer = setInterval(() => {
                const row = log.querySelector('.chatbot-pending');
                if (row && pending) row.textContent = pendingText();
            }, 1000);
            drawPending();
        }
        function stopPending() {
            pending = null;
            watching = null;
            clearInterval(pendingTimer);
            chat.clearPending();
            log.querySelector('.chatbot-pending')?.remove();
        }
        // Câu trả lời về khi khung chat đang ẩn: chấm đỏ trên nút Trợ lý và một thông báo ngắn.
        function announceReply() {
            toggle.classList.add('has-reply');
            toggle.setAttribute('aria-label', 'Trợ lý (có câu trả lời mới)');
            window.storeToast?.('Trợ lý đã trả lời. Bấm "Trợ lý" để xem.');
        }
        function render(messages, waitingOver = false) {
            log.replaceChildren(...messages.map(messageRow));
            drawPending();
            if (pending?.conversation !== conversation) {
                const retry = chat.retryControl(messages, resend, waitingOver);
                if (retry) log.append(retry);
            }
            log.scrollTop = log.scrollHeight;
            syncQuick();
        }
        // Nút "Gửi lại": gửi lại đúng câu hỏi chưa có trả lời qua đường gửi thường (vẫn chặn khi đang chờ).
        function resend(question) {
            if (sending || pending) return;
            input.value = question;
            form.requestSubmit();
        }
        // Không còn yêu cầu nào đang chờ trong trang này (đã chuyển trang, tải lại, hoặc mạng chập chờn): hỏi lại
        // server vài giây một lần tới khi có câu trả lời hoặc quá PENDING_LIMIT.
        const SESSION_ENDED =
            'Phiên đăng nhập đã hết nên chưa xem được câu trả lời. Bạn đăng nhập lại để xem tiếp nhé.';
        function watch(conversationId) {
            if (watching === conversationId) return;
            watching = conversationId;
            const tick = async () => {
                if (watching !== conversationId || pending?.conversation !== conversationId) return;
                if (Date.now() - pending.started > PENDING_LIMIT) {
                    stopPending();
                    if (conversation === conversationId && !fresh) {
                        try {
                            const messages = await api.request('/api/v1/conversations/' + conversationId + '/messages');
                            if (conversation === conversationId && !fresh) render(messages, true);
                        } catch {
                            log.append(
                                api.element(
                                    'p',
                                    'Chưa nhận được câu trả lời của trợ lý. Bạn gửi lại câu hỏi nhé.',
                                    'chatbot-note muted',
                                ),
                            );
                        }
                    }
                    return;
                }
                try {
                    const messages = await api.request('/api/v1/conversations/' + conversationId + '/messages');
                    if (watching !== conversationId) return;
                    if (messages.at(-1)?.sender === 'ASSISTANT') {
                        stopPending();
                        if (conversation === conversationId && !fresh) render(messages);
                        if (panel.hidden) announceReply();
                        return;
                    }
                } catch (error) {
                    if (error.status === 404 || error.status === 401) {
                        stopPending();
                        if (error.status === 401 && conversation === conversationId && !fresh) {
                            log.append(api.element('p', SESSION_ENDED, 'chatbot-note muted'));
                        }
                        return;
                    }
                }
                setTimeout(tick, POLL_MS);
            };
            setTimeout(tick, POLL_MS);
        }
        // Mở khung chat: nếu tin cuối là câu hỏi vừa gửi (từ trang trước) mà chưa có trả lời thì tiếp tục chờ.
        function resumeIfWaiting(messages) {
            if (sending || pending || fresh) return;
            const sentAt = chat.waitingSince(messages);
            if (sentAt === null) return;
            startPending(conversation, sentAt);
            watch(conversation);
        }
        toggle.addEventListener('click', async () => {
            panel.hidden = !panel.hidden;
            toggle.setAttribute('aria-expanded', String(!panel.hidden));
            if (panel.hidden) return;
            toggle.classList.remove('has-reply');
            toggle.removeAttribute('aria-label');
            if (!api.state.user) {
                log.replaceChildren(api.element('p', 'Đăng nhập để lưu và tiếp tục hội thoại.'));
                const link = api.element('a', 'Đăng nhập');
                link.href = api.authUrl('/login');
                log.append(link);
                return;
            }
            window.storeTrack?.('chatbot_open');
            chat.warmUp();
            try {
                if (!conversation && !fresh) {
                    const latest = (await api.request('/api/v1/conversations'))[0]?.id;
                    if (!fresh) conversation ||= latest;
                }
                if (conversation && !fresh) {
                    const requested = conversation;
                    const messages = await api.request('/api/v1/conversations/' + requested + '/messages');
                    if (!fresh && conversation === requested) {
                        render(messages);
                        resumeIfWaiting(messages);
                    }
                }
            } catch (error) {
                window.storeToast?.(error.message);
            }
            input.focus();
        });
        // Mở toàn trang: mang theo hội thoại đang xem để tiếp tục ở trang Trợ lý AI.
        document.getElementById('chatbot-expand')?.addEventListener('click', event => {
            event.currentTarget.href =
                conversation && !fresh ? '/assistant?c=' + encodeURIComponent(conversation) : '/assistant';
        });
        document.getElementById('chatbot-close').addEventListener('click', () => {
            panel.hidden = true;
            toggle.setAttribute('aria-expanded', 'false');
        });
        let sending = false;
        const stillAnswering = error => error.status === undefined || error.status === 409 || error.status >= 500;
        newButton?.addEventListener('click', () => {
            if (sending) return;
            conversation = null;
            fresh = true;
            log.replaceChildren(
                api.element('p', 'Cuộc trò chuyện mới. Bạn đang tìm sản phẩm gì?', 'chatbot-welcome muted'),
            );
            input.value = '';
            syncQuick();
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
            if (pending) {
                window.storeToast?.('Trợ lý đang trả lời câu hỏi trước. Bạn chờ câu trả lời rồi hỏi tiếp nhé.');
                return;
            }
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
                const target = conversation;
                log.querySelector('.chatbot-welcome')?.remove();
                log.querySelector('.chatbot-note')?.remove();
                log.querySelector('.chatbot-retry')?.remove();
                log.append(messageRow({sender: 'USER', content}));
                syncQuick();
                startPending(target);
                let messages;
                try {
                    messages = await api.request('/api/v1/conversations/' + target + '/messages', {
                        method: 'POST',
                        body: {content},
                    });
                } catch (error) {
                    // Mất kết nối, lỗi máy chủ hay trợ lý lỗi: server vẫn lưu câu trả lời hoặc câu báo lỗi (kèm nút
                    // "Gửi lại"), nên chuyển sang hỏi lại định kỳ thay vì bỏ ngang. 409: hội thoại đang chờ câu trước.
                    if (stillAnswering(error) && pending?.conversation === target) {
                        if (error.status === 409) window.storeToast?.(error.message);
                        else if (input.value.trim() === content) input.value = '';
                        watch(target);
                        return;
                    }
                    throw error;
                }
                stopPending();
                if (input.value.trim() === content) input.value = '';
                if (panel.hidden) announceReply();
                // Người dùng đã chuyển sang hội thoại khác trong lúc chờ: tin vẫn lưu vào hội thoại cũ, không vẽ đè.
                if (fresh || conversation !== target) return;
                render(messages);
            } catch (error) {
                stopPending();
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
            toggle.classList.remove('has-reply');
            toggle.removeAttribute('aria-label');
            const messages = await api.request('/api/v1/conversations/' + id + '/messages');
            if (!fresh && conversation === id) {
                render(messages);
                resumeIfWaiting(messages);
            }
        };
        // Tải trang khi câu hỏi ở trang trước còn đang chờ: tiếp tục theo dõi để báo khi có trả lời.
        if (api.state.user) {
            const saved = chat.loadPending();
            if (saved) {
                conversation = saved.conversation;
                startPending(saved.conversation, saved.started);
                watch(saved.conversation);
            }
        }
    } catch (error) {
        window.storeToast?.(error.message);
    }
})();
