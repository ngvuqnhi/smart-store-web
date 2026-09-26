const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const source = fs.readFileSync('src/main/resources/static/js/cart.js', 'utf8');

// Minimal browser boundary for testing persistence and cart actions, without a UI runner.
function setup(initial = '{}', blocked = false) {
    const badge = {textContent: '', hidden: true};
    const listeners = {};
    const messages = [];
    let stored = initial;
    const document = {
        querySelectorAll: selector => selector === '[data-cart-count]' ? [badge] : [],
        getElementById: () => null,
        addEventListener: (name, handler) => { listeners[name] = handler; }
    };
    const window = {storeToast: message => messages.push(message), addEventListener: (name, handler) => { listeners[name] = handler; }};
    const localStorage = {
        getItem: () => { if (blocked) throw Error('Blocked'); return stored; },
        setItem: (_, value) => { if (blocked) throw Error('Blocked'); stored = value; }
    };
    vm.runInNewContext(source, {document, window, localStorage, Intl, URL});
    return {
        badge, messages,
        cart: () => JSON.parse(stored),
        click: (id, stock = 10, disabled = false) => listeners.click({target: {closest: () => ({dataset: {addCart: id, cartStock: String(stock)}, disabled})}}),
        external: value => { stored = value; listeners.storage({key: 'smart-store.cart.v1'}); }
    };
}

test('stores quantities separately for each supplier offer and restores the badge', () => {
    const app = setup('{"dell-tech":2}');
    assert.equal(app.badge.textContent, '2');
    app.click('dell-tech'); app.click('dell-office');
    assert.deepEqual(app.cart(), {'dell-tech': 3, 'dell-office': 1});
    assert.equal(app.badge.textContent, '4');
});
test('prevents adding out-of-stock offers and quantities beyond stock', () => {
    const app = setup();
    app.click('sold-out', 0); app.click('disabled', 20, true);
    app.click('limited', 1); app.click('limited', 1);
    assert.deepEqual(app.cart(), {limited: 1});
    assert.match(app.messages.at(-1), /Đã đạt/);
});
test('rejects invalid persisted quantity values', () => {
    const app = setup('{"valid":2,"negative":-1,"string":"2","huge":999,"fraction":1.5}');
    assert.equal(app.badge.textContent, '2');
    app.click('valid');
    assert.deepEqual(app.cart(), {valid: 3});
});
test('recovers from corrupt localStorage without crashing', () => {
    const app = setup('{bad json');
    app.click('dell-tech'); app.click('dell-tech');
    assert.equal(app.badge.textContent, '2');
});
test('retains an in-memory cart and explains blocked browser storage', () => {
    const app = setup('{}', true);
    app.click('dell-tech'); app.click('dell-tech');
    assert.equal(app.badge.textContent, '2');
    assert.match(app.messages.at(-1), /chặn lưu giỏ/);
});
test('updates the badge when another tab updates or empties the cart', () => {
    const app = setup();
    app.external('{"dell-tech":3}');
    assert.equal(app.badge.textContent, '3');
    assert.equal(app.badge.hidden, false);
    app.external('{}');
    assert.equal(app.badge.hidden, true);
});
