const {test} = require('node:test');
const assert = require('node:assert/strict');
const {load} = require('./browser.cjs');

const html = `
    <div class="detail-visual"><div class="product-media">
        <div class="product-visual"></div>
        <img class="product-photo" src="https://cdn.example.com/a.png" alt="">
    </div></div>
    <div class="gallery-thumbs">
        <button type="button" class="gallery-thumb" data-gallery-src="https://cdn.example.com/a.png" aria-pressed="true"></button>
        <button type="button" class="gallery-thumb" data-gallery-src="https://cdn.example.com/b.png" aria-pressed="false"></button>
    </div>
    <article class="product-card"><div class="product-media"><img class="product-photo" src="https://cdn.example.com/broken.png" alt=""></div></article>`;

test('ảnh sản phẩm không tải được thì bị ẩn để icon danh mục bên dưới hiện ra', () => {
    const page = load({html});
    const broken = page.document.querySelector('.product-card .product-photo');
    broken.dispatchEvent(new page.window.Event('error'));
    assert.equal(broken.hidden, true);
    assert.equal(page.document.querySelector('.detail-visual .product-photo').hidden, false);
});

test('bấm ảnh nhỏ thì đổi ảnh lớn và đánh dấu ảnh đang xem', () => {
    const page = load({html});
    const [first, second] = page.document.querySelectorAll('.gallery-thumb');
    const main = page.document.querySelector('.detail-visual .product-photo');
    second.click();
    assert.equal(main.getAttribute('src'), 'https://cdn.example.com/b.png');
    assert.equal(second.getAttribute('aria-pressed'), 'true');
    assert.equal(first.getAttribute('aria-pressed'), 'false');
});

test('ảnh lớn đã lỗi vẫn hiện lại khi chọn ảnh khác', () => {
    const page = load({html});
    const main = page.document.querySelector('.detail-visual .product-photo');
    main.dispatchEvent(new page.window.Event('error'));
    assert.equal(main.hidden, true);
    page.document.querySelectorAll('.gallery-thumb')[1].click();
    assert.equal(main.hidden, false);
});

test('ảnh nhỏ không tải được thì ẩn cả nút, không để ô ảnh vỡ', () => {
    const page = load({
        html: `<div class="gallery-thumbs"><button type="button" class="gallery-thumb" data-gallery-src="https://cdn.example.com/x.png"><img src="https://cdn.example.com/x.png" alt=""></button></div>`,
    });
    const thumb = page.document.querySelector('.gallery-thumb');
    thumb.querySelector('img').dispatchEvent(new page.window.Event('error'));
    assert.equal(thumb.hidden, true);
});
