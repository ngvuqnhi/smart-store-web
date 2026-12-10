#!/usr/bin/env node
// Chat thử với AI Shopping Advisor ngay trên Terminal (gọi thẳng API, không qua web).
// Chạy: node scripts/ai-chat.mjs        (đổi server: AI_BASE_URL=https://... node scripts/ai-chat.mjs)
// Lệnh trong lúc chat: /lichsu  /moi  /json  /thoat
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import readline from 'node:readline/promises';
import {randomUUID} from 'node:crypto';

const BASE = (process.env.AI_BASE_URL || 'https://it-seller-advisor.onrender.com').replace(/\/$/, '');
const OUT = path.join(os.tmpdir(), 'ai-chat');
fs.mkdirSync(OUT, {recursive: true});

const c = (code, text) => (process.stdout.isTTY ? `\x1b[${code}m${text}\x1b[0m` : text);
const dim = text => c('2', text);
const bold = text => c('1', text);
const money = value => (value == null ? '—' : Number(value).toLocaleString('vi-VN') + ' ₫');

let session = null; // {id, token, version}
let turn = 0;
let lastEnvelope = null;

async function call(method, urlPath, body, timeoutMs = 180000) {
    const res = await fetch(BASE + urlPath, {
        method,
        headers: {
            'Content-Type': 'application/json',
            ...(session?.token ? {Authorization: 'Bearer ' + session.token} : {}),
        },
        body: body ? JSON.stringify(body) : undefined,
        signal: AbortSignal.timeout(timeoutMs),
    });
    const text = await res.text();
    let json = text;
    try {
        json = JSON.parse(text);
    } catch {
        // giữ nguyên text
    }
    return {status: res.status, json};
}

async function newSession() {
    if (session) await call('DELETE', `/sessions/${session.id}`).catch(() => {});
    const r = await call('POST', '/sessions');
    if (r.status !== 201) throw new Error(`Tạo phiên lỗi ${r.status}: ${JSON.stringify(r.json)}`);
    session = {id: r.json.session_id, token: r.json.session_token, version: r.json.version};
    turn = 0;
    console.log(dim(`Phiên mới ${session.id} (version ${session.version}). Token giữ trong script, không in ra.`));
}

function show(envelope, seconds) {
    const r = envelope.response || {};
    console.log();
    console.log(bold(`Trợ lý`) + dim(` · ${r.status} · ${seconds}s · version ${envelope.version}`));
    console.log(String(r.answer || '').trim());
    if (r.progress?.length) {
        console.log();
        console.log(dim('Các bước đã thực hiện: ' + r.progress.map(p => `${p.label}${p.status === 'completed' ? '' : ' (' + p.status + ')'}`).join(' → ')));
    }
    if (r.product_table?.length) {
        console.log();
        console.log(bold('Bảng sản phẩm (product_table)'));
        for (const p of r.product_table) {
            const specs = [
                p.cpu,
                p.ram_gb != null && `RAM ${p.ram_gb}GB`,
                p.storage_gb != null && `${p.storage_gb}GB`,
                p.display_size_inch != null && `${p.display_size_inch}"`,
                p.weight_kg != null && `${p.weight_kg}kg`,
            ].filter(Boolean);
            console.log(
                `  • ${p.name}\n    ${money(p.price_vnd)} · ${p.availability_status ?? '—'}` +
                    (specs.length ? ' · ' + specs.join(' · ') : '') +
                    dim(`\n    product_id ${String(p.product_id).slice(0, 12)}…`),
            );
        }
    }
    for (const s of r.selected_products || []) {
        const name = r.product_table?.find(p => p.product_id === s.product_id)?.name?.slice(0, 50) || s.product_id.slice(0, 12);
        console.log(dim(`  Lý do chọn ${name}: ${s.reason}` + (s.limitations?.length ? ` | Hạn chế: ${s.limitations.join('; ')}` : '')));
    }
    const req = r.requirements;
    if (req) {
        console.log(dim(`Yêu cầu AI hiểu: ${JSON.stringify({hard: req.hard_constraints, soft: req.soft_intents, open: req.open_questions})}`));
    }
    if (r.confidence_level) console.log(dim(`Độ tin cậy: ${r.confidence_level}`));
}

async function send(query) {
    const body = {request_id: randomUUID(), expected_version: session.version, query};
    const started = Date.now();
    const timer = process.stdout.isTTY && setInterval(() => process.stdout.write(dim(`\r  đang xử lý… ${Math.round((Date.now() - started) / 1000)}s`)), 1000);
    let r;
    try {
        for (let attempt = 1; ; attempt++) {
            try {
                r = await call('POST', `/sessions/${session.id}/messages`, body);
                if (r.status === 503 && attempt < 3) continue; // tài liệu: 503 thì thử lại cùng request_id
                break;
            } catch (error) {
                if (attempt >= 3) throw error;
                // timeout/mạng: gửi lại đúng request_id cũ để AI không chạy lại model
            }
        }
    } finally {
        if (timer) {
            clearInterval(timer);
            process.stdout.write('\r' + ' '.repeat(40) + '\r');
        }
    }
    const seconds = ((Date.now() - started) / 1000).toFixed(1);
    if (r.status === 200 || r.status === 502) {
        lastEnvelope = r.json;
        session.version = r.json.version;
        fs.writeFileSync(path.join(OUT, `turn${++turn}.json`), JSON.stringify(r.json, null, 2));
        show(r.json, seconds);
        console.log(dim(`(JSON đầy đủ: ${path.join(OUT, `turn${turn}.json`)})`));
    } else if (r.status === 409) {
        const latest = await call('GET', `/sessions/${session.id}?after=0&limit=1`);
        if (latest.json?.version != null) session.version = latest.json.version;
        console.log(`409: ${JSON.stringify(r.json)}. Đã lấy version mới nhất (${session.version}), gửi lại câu hỏi nhé.`);
    } else {
        console.log(`Lỗi ${r.status}: ${JSON.stringify(r.json).slice(0, 500)}`);
    }
}

async function history() {
    const r = await call('GET', `/sessions/${session.id}?after=0&limit=50`);
    if (r.status !== 200) return console.log(`Lỗi ${r.status}: ${JSON.stringify(r.json)}`);
    console.log(dim(`version ${r.json.version} · ${r.json.turns.length} lượt · has_more ${r.json.has_more}`));
    for (const t of r.json.turns) {
        console.log(`  Bạn: ${t.query}`);
        console.log(dim(`  AI (${t.result?.response?.status ?? t.result?.status ?? '?'}): ${String(t.result?.response?.answer ?? t.result?.answer ?? '').slice(0, 160).replace(/\n/g, ' ')}…`));
    }
}

const health = await call('GET', '/health', undefined, 120000).catch(error => ({status: 0, json: String(error)}));
console.log(dim(`Server ${BASE} · /health ${health.status} ${JSON.stringify(health.json)}`));
if (health.status !== 200) process.exit(1);
await newSession();
console.log(dim('Gõ câu hỏi rồi Enter. Lệnh: /lichsu (xem lịch sử) · /moi (phiên mới) · /json (JSON lượt cuối) · /thoat'));

const rl = readline.createInterface({input: process.stdin, output: process.stdout});
rl.on('SIGINT', () => rl.close());
try {
    while (true) {
        let line;
        try {
            line = (await rl.question('\n' + bold('Bạn: '))).trim();
        } catch {
            break;
        }
        if (!line) continue;
        if (line === '/thoat') break;
        if (line === '/moi') await newSession();
        else if (line === '/lichsu') await history();
        else if (line === '/json') console.log(JSON.stringify(lastEnvelope, null, 2));
        else await send(line).catch(error => console.log('Lỗi mạng: ' + error.message));
    }
} finally {
    rl.close();
    if (session) {
        await call('DELETE', `/sessions/${session.id}`).catch(() => {});
        console.log(dim('\nĐã xoá phiên trên server.'));
    }
}
