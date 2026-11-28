const {test} = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
function setup() {
    const calls = [];
    const sandbox = {
        window: {},
        // api.js gắn class is-admin lên <html>; môi trường giả này chỉ cần đủ để gọi được.
        document: {documentElement: {classList: {toggle() {}}}},
        Headers,
        URLSearchParams,
        BigInt,
        fetch: async (path, options) => {
            calls.push({path, options});
            if (path.endsWith('/csrf'))
                return {ok: true, status: 200, json: async () => ({headerName: 'X-CSRF-TOKEN', token: 'masked-token'})};
            if (path.endsWith('/me')) return {ok: false, status: 401, json: async () => ({message: 'login'})};
            return {ok: true, status: 200, json: async () => ({saved: true})};
        },
    };
    vm.runInNewContext(fs.readFileSync('src/main/resources/static/js/api.js', 'utf8'), sandbox);
    return {api: sandbox.window.storeApi, calls};
}
test('formats high precision money without converting integer part to Number', async () => {
    const {api} = setup();
    await api.ready;
    assert.equal(api.money('99999999999999999.99'), '99.999.999.999.999.999,99 ₫');
    assert.equal(api.money('25990000.00'), '25.990.000 ₫');
    assert.equal(api.money(null), 'Chưa có giá');
});
test('money accepts any number of decimals from the data source', async () => {
    const {api} = setup();
    await api.ready;
    assert.equal(api.money('1690000.0000'), '1.690.000 ₫');
    assert.equal(api.money('1690000'), '1.690.000 ₫');
    assert.equal(api.money('1690000.5000'), '1.690.000,5 ₫');
    assert.equal(api.money('abc'), 'Giá không hợp lệ');
});
test('write requests carry same-origin credentials and CSRF; login keeps form encoding', async () => {
    const {api, calls} = setup();
    await api.ready;
    await api.request('/api/v1/cart/items/id', {method: 'PUT', body: {quantity: 2}});
    let request = calls.at(-1);
    assert.equal(request.options.headers.get('X-CSRF-TOKEN'), 'masked-token');
    assert.equal(request.options.credentials, 'same-origin');
    assert.equal(request.options.body, '{"quantity":2}');
    const form = new URLSearchParams({email: 'a@example.test', password: 'test'});
    await api.request('/api/v1/auth/login', {method: 'POST', body: form});
    request = calls.at(-1);
    assert.equal(request.options.body, form);
    assert.equal(request.options.headers.has('Content-Type'), false);
});
