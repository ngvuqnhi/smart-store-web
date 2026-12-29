'use strict';
// Trang Trợ lý AI (/assistant): hội thoại đã lưu ở cột trái, khung chat ở giữa, ô nhập ở dưới như ứng dụng chat.
// Hội thoại đang mở nằm trên URL (?c=id) để tải lại trang, quay lại hay chia sẻ link vẫn mở đúng hội thoại.
(async () => {
    const api = window.storeApi;
    const chat = window.storeChat;
    const $ = id => document.getElementById(id);
    const log = $('assistant-log');
    if (!log || !chat) return;
    const scroller = $('assistant-scroll');
    const welcome = $('assistant-welcome');
    const form = $('assistant-form');
    const input = $('assistant-input');
    const send = form.querySelector('button[type=submit]');
    const hint = $('assistant-hint');
    const list = $('assistant-history');
    const more = $('assistant-more');
    const newButton = $('assistant-new');
    const title = $('assistant-title');
    const sidebar = $('assistant-sidebar');
    const menu = $('assistant-menu');
    const backdrop = $('assistant-backdrop');
    const DEFAULT_TITLE = title.textContent;
    const DEFAULT_HINT = hint.textContent.trim();
    const PAGE_SIZE = 20;

    let current = null; // hội thoại đang xem; null là cuộc trò chuyện mới chưa gửi câu nào
    let pending = null; // {conversation, started}: câu hỏi đang chờ trả lời, mỗi lúc một câu
    let sending = false;
    const stillAnswering = error => error.status === undefined || error.status === 409 || error.status >= 500;
    let watching = null;
    let ticker = null;
    let loadToken = 0;
    let historyPage = 0;
    const items = new Map(); // id → {li, link, conversation}

    // ---- Khung chat ----
    function scrollToEnd() {
        scroller.scrollTop = scroller.scrollHeight;
    }
    function showWelcome(show) {
        welcome.hidden = !show;
        log.hidden = show;
    }
    function autosize() {
        input.style.height = 'auto';
        input.style.height = Math.min(input.scrollHeight, 200) + 'px';
    }
    function syncComposer() {
        const busy = sending || Boolean(pending);
        send.disabled = busy;
        hint.textContent = pending
            ? 'Trợ lý đang trả lời câu hỏi trước. Bạn vẫn xem được các hội thoại khác trong lúc chờ.'
            : DEFAULT_HINT;
    }
    const pendingText = () =>
        'Trợ lý đang tìm sản phẩm… ' + Math.round((Date.now() - pending.started) / 1000) + ' giây';
    function drawPending() {
        log.querySelector('.chatbot-pending')?.remove();
        if (!pending || pending.conversation !== current) return;
        const row = api.element('div', pendingText(), 'chatbot-pending muted');
        row.setAttribute('role', 'status');
        log.append(row);
        scrollToEnd();
    }
    function render(messages, waitingOver = false) {
        log.replaceChildren(...messages.map(chat.messageRow));
        showWelcome(!messages.length);
        drawPending();
        if (pending?.conversation !== current) {
            const retry = chat.retryControl(messages, resend, waitingOver);
            if (retry) log.append(retry);
        }
        scrollToEnd();
        document.dispatchEvent(new Event('favorites-refresh'));
    }
    // Nút "Gửi lại": gửi lại đúng câu hỏi chưa có trả lời qua đường gửi thường (vẫn chặn khi đang chờ).
    function resend(question) {
        if (sending || pending) return;
        input.value = question;
        autosize();
        submit();
    }
    function note(text) {
        log.querySelector('.chatbot-note')?.remove();
        log.append(api.element('p', text, 'chatbot-note muted'));
        scrollToEnd();
    }

    // ---- Danh sách hội thoại ----
    function markItem(id, state) {
        const link = items.get(id)?.link;
        if (!link) return;
        link.classList.toggle('is-pending', state === 'pending');
        link.classList.toggle('has-reply', state === 'reply');
    }
    function highlight() {
        for (const [id, {link}] of items) {
            link.classList.toggle('is-active', id === current);
            if (id === current) link.setAttribute('aria-current', 'page');
            else link.removeAttribute('aria-current');
        }
    }
    function historyItem(conversation) {
        const li = api.element('li');
        const link = api.element('a', undefined, 'assistant-history-link');
        link.href = '/assistant?c=' + encodeURIComponent(conversation.id);
        link.title = conversation.title || 'Hội thoại';
        link.append(
            api.element('span', conversation.title || 'Hội thoại', 'assistant-history-title'),
            api.element('span', api.dateTime(conversation.updated_at), 'assistant-history-time'),
        );
        // Bấm thường thì mở ngay trong trang; Ctrl/⌘ + bấm vẫn mở tab mới như link bình thường.
        link.addEventListener('click', event => {
            if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
            event.preventDefault();
            closeSidebar();
            if (conversation.id !== current) open(conversation.id, {push: true});
        });
        li.append(link);
        items.set(conversation.id, {li, link, conversation});
        if (pending?.conversation === conversation.id) markItem(conversation.id, 'pending');
        return li;
    }
    /** Hội thoại vừa có tin mới lên đầu danh sách (như sắp xếp theo lần cập nhật của server). */
    function moveToTop(conversation) {
        const updated = {...(items.get(conversation.id)?.conversation || {}), ...conversation};
        const old = items.get(conversation.id);
        const li = historyItem(updated);
        if (old) {
            li.firstChild.className = old.link.className;
            old.li.remove();
        }
        list.querySelector('.assistant-history-empty')?.remove();
        list.prepend(li);
        highlight();
    }
    async function loadHistory() {
        more.disabled = true;
        try {
            const rows = await api.request('/api/v1/conversations?page=' + historyPage + '&size=' + PAGE_SIZE);
            historyPage += 1;
            for (const conversation of rows) if (!items.has(conversation.id)) list.append(historyItem(conversation));
            more.hidden = rows.length < PAGE_SIZE;
            if (!items.size && !list.querySelector('.assistant-history-empty')) {
                list.append(api.element('li', 'Chưa có hội thoại nào.', 'assistant-history-empty muted'));
            }
            highlight();
        } finally {
            more.disabled = false;
        }
    }

    // ---- Mở hội thoại, URL ----
    function setUrl(id, mode) {
        if (!mode) return;
        const url = id ? '/assistant?c=' + encodeURIComponent(id) : '/assistant';
        if (url === location.pathname + location.search) return;
        if (mode === 'push') window.history.pushState(null, '', url);
        else window.history.replaceState(null, '', url);
    }
    function startNew(mode) {
        current = null;
        loadToken += 1;
        setUrl(null, mode);
        highlight();
        title.textContent = DEFAULT_TITLE;
        log.replaceChildren();
        showWelcome(true);
        input.value = '';
        autosize();
        input.focus();
    }
    async function open(id, {push = false} = {}) {
        current = id;
        const token = ++loadToken;
        setUrl(id, push ? 'push' : null);
        highlight();
        if (pending?.conversation !== id) markItem(id, null);
        title.textContent = items.get(id)?.conversation.title || DEFAULT_TITLE;
        showWelcome(false);
        log.replaceChildren(api.element('p', 'Đang tải hội thoại…', 'muted assistant-loading'));
        try {
            const messages = await api.request('/api/v1/conversations/' + encodeURIComponent(id) + '/messages');
            if (token !== loadToken) return;
            render(messages);
            resumeIfWaiting(messages);
        } catch (error) {
            if (token !== loadToken) return;
            if (error.status === 404 || error.status === 400) {
                window.storeToast?.('Không tìm thấy hội thoại này. Bắt đầu cuộc trò chuyện mới.');
                startNew('replace');
                return;
            }
            log.replaceChildren();
            note(error.message);
        }
    }

    // ---- Chờ câu trả lời ----
    function startPending(id, started = Date.now()) {
        pending = {conversation: id, started};
        chat.savePending(pending);
        clearInterval(ticker);
        ticker = setInterval(() => {
            const row = log.querySelector('.chatbot-pending');
            if (row && pending) row.textContent = pendingText();
        }, 1000);
        markItem(id, 'pending');
        drawPending();
        syncComposer();
    }
    function stopPending() {
        if (pending) markItem(pending.conversation, null);
        pending = null;
        watching = null;
        clearInterval(ticker);
        chat.clearPending();
        log.querySelector('.chatbot-pending')?.remove();
        syncComposer();
    }
    /** Câu trả lời đã về: vẽ nếu đang xem hội thoại đó, không thì chấm đỏ ở danh sách và báo ngắn. */
    function delivered(id, messages) {
        const item = items.get(id);
        if (item) moveToTop({...item.conversation, updated_at: new Date().toISOString()});
        if (current === id) {
            render(messages);
            return;
        }
        markItem(id, 'reply');
        window.storeToast?.('Trợ lý đã trả lời trong hội thoại “' + (item?.conversation.title || 'trước') + '”.');
    }
    // Trang không còn giữ request gửi câu hỏi (tải lại, chuyển trang, mạng chập chờn): hỏi lại server định kỳ.
    function watch(id) {
        if (watching === id) return;
        watching = id;
        const tick = async () => {
            if (watching !== id || pending?.conversation !== id) return;
            if (Date.now() - pending.started > chat.PENDING_LIMIT) {
                stopPending();
                if (current !== id) return;
                try {
                    const messages = await api.request('/api/v1/conversations/' + encodeURIComponent(id) + '/messages');
                    if (current === id) render(messages, true);
                } catch {
                    note('Chưa nhận được câu trả lời của trợ lý. Bạn gửi lại câu hỏi nhé.');
                }
                return;
            }
            try {
                const messages = await api.request('/api/v1/conversations/' + encodeURIComponent(id) + '/messages');
                if (watching !== id) return;
                if (messages.at(-1)?.sender === 'ASSISTANT') {
                    stopPending();
                    delivered(id, messages);
                    return;
                }
            } catch (error) {
                if (error.status === 404 || error.status === 401) {
                    stopPending();
                    if (error.status === 401 && current === id) {
                        note(
                            'Phiên đăng nhập đã hết nên chưa xem được câu trả lời. Bạn đăng nhập lại để xem tiếp nhé.',
                        );
                    }
                    return;
                }
            }
            setTimeout(tick, chat.pollMs());
        };
        setTimeout(tick, chat.pollMs());
    }
    function resumeIfWaiting(messages) {
        if (sending || pending) return;
        const sentAt = chat.waitingSince(messages);
        if (sentAt === null) return;
        startPending(current, sentAt);
        watch(current);
    }

    // ---- Gửi câu hỏi ----
    async function submit() {
        if (!api.state.user) {
            api.navigate(api.authUrl('/login'));
            return;
        }
        const content = input.value.trim();
        if (!content || sending || pending) return;
        sending = true;
        syncComposer();
        try {
            if (!current) {
                const heading = content.slice(0, 200);
                const created = await api.request('/api/v1/conversations', {
                    method: 'POST',
                    body: {title: heading},
                });
                // eslint-disable-next-line require-atomic-updates
                current = created.id;
                loadToken += 1;
                setUrl(current, 'push');
                moveToTop({id: created.id, title: heading, updated_at: new Date().toISOString()});
                title.textContent = heading;
            }
            const target = current;
            log.querySelector('.chatbot-note')?.remove();
            log.querySelector('.chatbot-retry')?.remove();
            log.querySelector('.assistant-loading')?.remove();
            showWelcome(false);
            log.append(chat.messageRow({sender: 'USER', content}));
            input.value = '';
            autosize();
            startPending(target);
            let messages;
            try {
                messages = await api.request('/api/v1/conversations/' + encodeURIComponent(target) + '/messages', {
                    method: 'POST',
                    body: {content},
                });
            } catch (error) {
                // Mất kết nối, lỗi máy chủ hay trợ lý lỗi: server vẫn lưu câu trả lời hoặc câu báo lỗi (kèm nút
                // "Gửi lại"), nên chuyển sang hỏi lại định kỳ thay vì bỏ ngang. 409: hội thoại đang chờ câu trước,
                // câu này không được lưu nên trả lại vào ô nhập.
                if (stillAnswering(error) && pending?.conversation === target) {
                    if (error.status === 409) {
                        window.storeToast?.(error.message);
                        if (!input.value) {
                            input.value = content;
                            autosize();
                        }
                    }
                    watch(target);
                    return;
                }
                throw error;
            }
            stopPending();
            delivered(target, messages);
        } catch (error) {
            stopPending();
            // Giữ lại câu hỏi để gửi lại (nếu người dùng chưa gõ câu khác).
            if (!input.value) {
                input.value = content;
                autosize();
            }
            if (current) note('Trợ lý chưa trả lời được: ' + error.message + ' Bạn thử gửi lại nhé.');
            else window.storeToast?.(error.message);
        } finally {
            // eslint-disable-next-line require-atomic-updates
            sending = false;
            syncComposer();
        }
    }

    // ---- Cột lịch sử trên màn hình nhỏ ----
    function closeSidebar() {
        if (!sidebar.classList.contains('is-open')) return;
        sidebar.classList.remove('is-open');
        backdrop.hidden = true;
        menu.setAttribute('aria-expanded', 'false');
    }
    menu.addEventListener('click', () => {
        const show = !sidebar.classList.contains('is-open');
        sidebar.classList.toggle('is-open', show);
        backdrop.hidden = !show;
        menu.setAttribute('aria-expanded', String(show));
        if (show) newButton.focus();
    });
    backdrop.addEventListener('click', closeSidebar);
    document.addEventListener('keydown', event => {
        if (event.key === 'Escape' && sidebar.classList.contains('is-open')) {
            closeSidebar();
            menu.focus();
        }
    });

    // ---- Sự kiện chung ----
    form.addEventListener('submit', event => {
        event.preventDefault();
        submit();
    });
    // Enter gửi, Shift + Enter xuống dòng; không gửi khi bộ gõ tiếng Việt còn đang ghép chữ.
    input.addEventListener('keydown', event => {
        if (event.key !== 'Enter' || event.shiftKey || event.isComposing || event.keyCode === 229) return;
        event.preventDefault();
        if (!send.disabled) submit();
    });
    input.addEventListener('input', autosize);
    for (const button of document.querySelectorAll('[data-assistant-prompt]')) {
        button.addEventListener('click', () => {
            input.value = button.dataset.assistantPrompt;
            autosize();
            submit();
        });
    }
    newButton.addEventListener('click', () => {
        closeSidebar();
        if (current) startNew('push');
        else input.focus();
    });
    more.addEventListener('click', () => loadHistory().catch(error => window.storeToast?.(error.message)));
    window.addEventListener('popstate', () => {
        const id = new URLSearchParams(location.search).get('c');
        if (id) open(id);
        else startNew();
    });

    try {
        await api.ready;
        if (api.isAdmin()) {
            $('assistant-welcome-title').textContent = 'Tài khoản quản trị không dùng trợ lý';
            $('assistant-welcome-text').textContent =
                'Trợ lý mua sắm dành cho khách hàng. Đăng nhập bằng tài khoản khách hàng để trò chuyện.';
            $('assistant-prompts').hidden = true;
            form.hidden = true;
            sidebar.hidden = true;
            menu.hidden = true;
            return;
        }
        if (!api.state.user) {
            const guest = api.element('li', 'Đăng nhập để lưu và xem lại các hội thoại. ', 'assistant-history-empty');
            const link = api.element('a', 'Đăng nhập');
            link.href = api.authUrl('/login');
            guest.append(link);
            list.append(guest);
            newButton.hidden = true;
            input.placeholder = 'Đăng nhập để trò chuyện với trợ lý';
            return;
        }
        window.storeTrack?.('chatbot_open');
        chat.warmUp();
        const requested = new URLSearchParams(location.search).get('c');
        const saved = chat.loadPending();
        if (saved) startPending(saved.conversation, saved.started);
        const history = loadHistory().catch(error => window.storeToast?.(error.message));
        if (requested) await open(requested);
        else if (saved) {
            setUrl(saved.conversation, 'replace');
            await open(saved.conversation);
        } else startNew();
        if (saved) watch(saved.conversation);
        await history;
        if (current && items.has(current)) title.textContent = items.get(current).conversation.title;
    } catch (error) {
        window.storeToast?.(error.message);
    }
})();
