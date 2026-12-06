const {test} = require('node:test');
const assert = require('node:assert/strict');
const {load, settle} = require('./browser.cjs');

const html = `
    <button type="button" data-dialog-open="spec-dialog">Thông số</button>
    <dialog id="spec-dialog"><div class="info-dialog-head"><h2>Thông số kỹ thuật</h2>
        <button type="button" data-dialog-close>✕</button></div><div class="info-dialog-body"><p>CPU</p></div></dialog>`;

function stubDialog(window) {
    window.HTMLDialogElement.prototype.showModal = function () {
        this.open = true;
    };
    window.HTMLDialogElement.prototype.close = function () {
        this.open = false;
    };
}

async function finish(page) {
    await page.window.storeApi.ready.catch(() => {});
    await settle();
    page.close();
}

test('nút trên thanh thông tin nhanh mở đúng hộp thoại', async () => {
    const page = load({html, before: stubDialog});
    const dialog = page.document.getElementById('spec-dialog');
    page.document.querySelector('[data-dialog-open]').click();
    assert.equal(dialog.open, true);
    await finish(page);
});

test('nút đóng và bấm ra ngoài nội dung đều đóng hộp thoại, bấm bên trong thì không', async () => {
    const page = load({html, before: stubDialog});
    const dialog = page.document.getElementById('spec-dialog');
    const opener = page.document.querySelector('[data-dialog-open]');
    opener.click();
    dialog.querySelector('.info-dialog-body p').click();
    assert.equal(dialog.open, true);
    dialog.querySelector('[data-dialog-close]').click();
    assert.equal(dialog.open, false);
    opener.click();
    dialog.click();
    assert.equal(dialog.open, false);
    await finish(page);
});
