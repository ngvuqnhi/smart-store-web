// Chạy các script thật trong static/js bên trong một DOM giả (jsdom), với fetch do test điều khiển.
const fs = require('node:fs');
const path = require('node:path');
const {JSDOM, VirtualConsole} = require('jsdom');

const scriptDir = path.join(__dirname, '../../main/resources/static/js');

function json(status, body) {
    return new Response(status === 204 ? null : JSON.stringify(body), {
        status,
        headers: {'Content-Type': 'application/json'},
    });
}

/**
 * @param {object} options
 * @param {string} options.html nội dung <body>
 * @param {string[]} options.scripts tên file trong static/js, nạp theo thứ tự sau api.js và main.js
 * @param {object|null} options.user kết quả GET /api/v1/me (null = khách chưa đăng nhập)
 * @param {(request: {method: string, path: string, body: any}) => Response|undefined} options.route
 *        trả Response cho các API còn lại; undefined nghĩa là 404
 * @param {(window: Window) => void} [options.before] chạy trước khi nạp script (gắn spy, dữ liệu sessionStorage)
 */
function load({html = '', scripts = [], user = null, route = () => undefined, before, url = 'http://localhost/'}) {
    const virtualConsole = new VirtualConsole(); // nuốt cảnh báo "navigation not implemented" của jsdom
    const dom = new JSDOM(`<!doctype html><html><body>${html}<div id="toast" hidden></div></body></html>`, {
        url,
        runScripts: 'outside-only',
        virtualConsole,
    });
    const {window} = dom;
    const requests = [];
    window.fetch = async (target, init = {}) => {
        const method = init.method || 'GET';
        let body = init.body;
        if (typeof body === 'string') body = JSON.parse(body);
        const request = {method, path: String(target), body, headers: init.headers};
        requests.push(request);
        if (request.path === '/api/v1/auth/csrf') return json(200, {headerName: 'X-CSRF-TOKEN', token: 't'});
        if (request.path === '/api/v1/me' && method === 'GET') {
            return user ? json(200, user) : json(401, {message: 'Bạn cần đăng nhập.'});
        }
        return route(request) ?? json(404, {message: 'Không tìm thấy dữ liệu.'});
    };
    before?.(window);
    for (const file of ['api.js', 'main.js', ...scripts]) {
        window.eval(fs.readFileSync(path.join(scriptDir, file), 'utf8'));
    }
    return {window, document: window.document, requests, close: () => window.close()};
}

/** Chờ các promise/microtask của script chạy xong cho tới khi điều kiện đúng. */
async function until(condition, timeout = 2000) {
    const start = Date.now();
    while (!condition()) {
        if (Date.now() - start > timeout) throw new Error('Hết thời gian chờ điều kiện trong test');
        await new Promise(resolve => setTimeout(resolve, 5));
    }
}

const settle = () => new Promise(resolve => setTimeout(resolve, 30));

module.exports = {load, json, until, settle};
