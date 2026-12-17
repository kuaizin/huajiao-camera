/**
 * 画胶相机 · 诊断报告接收端
 *
 * POST /report    接收 App 上传的诊断报告（JSON），追加写入 reports.jsonl
 * GET  /reports  读取全部已收到的报告（开发者用）
 * GET  /health   健康检查
 *
 * ── 开发者通道（v1.26 新增）────────────────────────────────────
 * POST /devauth   用开发者口令换一个短期 token（能力由服务端裁定，App 里没有口令）
 * POST /upload    上传**原始录像文件**（不转码、不压缩），需带 X-Dev-Token
 * GET  /uploads   列出已上传的文件，需带 X-Dev-Token
 * GET  /file/<id> 下载已上传的文件，需带 X-Dev-Token
 *
 * 这一份 server.js 同时跑在两个地方：
 *   1) 开发机本地（node server.js）——手机连局域网直传，文件落在本机磁盘，永久可取；
 *   2) WorkBuddy 沙箱（公网域名）——人在外面时的兜底，但沙箱实例会被回收，
 *      所以沙箱上的文件要尽快下载走。
 * 两边用同一份 dev-secret.json，口令一致，App 里输一次就能两边都用。
 */
const http = require('http');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const PORT = process.env.PORT || 8730;
const FILE = path.join(__dirname, 'reports.jsonl');
const MAX_BODY = 1024 * 1024; // 1MB 上限（仅针对 /report 文本报告）
const MAX_REPORTS_BYTES = 8 * 1024 * 1024; // 报告库总上限 8MB（公开接口，防刷爆磁盘）

// ---------- 开发者通道配置 ----------
const SECRET_FILE = process.env.DEV_SECRET_FILE || path.join(__dirname, 'dev-secret.json');
const UPLOAD_DIR = process.env.DEV_UPLOAD_DIR || path.join(__dirname, 'uploads');
const TOKEN_TTL_MS = 30 * 60 * 1000;   // token 有效期 30 分钟
const MAX_UPLOAD = 300 * 1024 * 1024;   // 单个原文件上限 300MB
const MAX_TOKEN_USES = 50;             // 一个 token 最多服务多少次上传

/** token -> { exp, uses } */
const TOKENS = new Map();

/** 口令密钥：只存盐和哈希，明文不进任何文件。 */
let SECRET = null;
try {
  const raw = JSON.parse(fs.readFileSync(SECRET_FILE, 'utf8'));
  if (raw && raw.salt && raw.hash) SECRET = raw;
} catch (e) {
  console.error('未找到开发者密钥文件（' + SECRET_FILE + '），开发者通道将保持关闭');
}

try {
  fs.mkdirSync(UPLOAD_DIR, { recursive: true });
} catch (e) {
  console.error('上传目录创建失败', e && e.message);
}

/** 常数时间比较，避免按字节提前返回泄露信息。 */
function safeEqualHex(a, b) {
  if (typeof a !== 'string' || typeof b !== 'string') return false;
  const ba = Buffer.from(a, 'utf8');
  const bb = Buffer.from(b, 'utf8');
  if (ba.length !== bb.length) return false;
  return crypto.timingSafeEqual(ba, bb);
}

/** 校验开发者口令。 */
function verifyCode(code) {
  if (!SECRET) return false;
  if (typeof code !== 'string' || code.length === 0 || code.length > 256) return false;
  const h = crypto.createHash('sha256').update(SECRET.salt + code, 'utf8').digest('hex');
  return safeEqualHex(h, SECRET.hash);
}

function issueToken() {
  const token = crypto.randomBytes(24).toString('hex');
  TOKENS.set(token, { exp: Date.now() + TOKEN_TTL_MS, uses: 0 });
  return token;
}

function tokenValid(token) {
  if (!token) return false;
  const t = TOKENS.get(token);
  if (!t) return false;
  if (Date.now() > t.exp) {
    TOKENS.delete(token);
    return false;
  }
  if (t.uses >= MAX_TOKEN_USES) return false;
  return true;
}

/** 清理过期 token，避免长期运行内存堆积。 */
setInterval(() => {
  const now = Date.now();
  for (const [k, v] of TOKENS) {
    if (now > v.exp) TOKENS.delete(k);
  }
}, 5 * 60 * 1000).unref();

/** 把上传文件名收拾成安全的 basename。 */
function safeName(raw) {
  let s = String(raw || '');
  // App 端用 URLEncoder 编码文件名：空格变 '+'，而 decodeURIComponent 不还原 '+'，
  // 所以先把 '+' 换回 %20 再解码，中文文件名才不会被拆坏。
  s = s.replace(/\+/g, '%20');
  try {
    s = decodeURIComponent(s);
  } catch (e) {
    // 解码失败就用原始串，不因为一个坏名字丢掉整个上传
  }
  s = s.replace(/[\\/:*?"<>|\x00-\x1f]/g, '_').trim();
  if (!s) s = 'video.mp4';
  if (s.length > 80) s = s.slice(-80);
  return s;
}

// ---------- 基础读写 ----------
function append(rec) {
  try {
    // 总量保护：/report 是公开接口，任何人都能往里灌数据。
    // 不设上限的话，一个脚本就能把沙箱磁盘写爆。
    // 超限时砍掉最早的一半记录，保证服务始终可用。
    try {
      const st = fs.statSync(FILE);
      if (st.size > MAX_REPORTS_BYTES) {
        const lines = fs.readFileSync(FILE, 'utf8').split('\n').filter(Boolean);
        const keep = lines.slice(Math.ceil(lines.length / 2));
        fs.writeFileSync(FILE, keep.join('\n') + (keep.length ? '\n' : ''), 'utf8');
        console.log('报告库超过 ' + MAX_REPORTS_BYTES + ' 字节，已清理最早的一半');
      }
    } catch (e) {
      // 文件还不存在，属于正常情况，忽略
    }
    fs.appendFileSync(FILE, JSON.stringify(rec) + '\n', 'utf8');
  } catch (e) {
    console.error('写入失败', e && e.message);
  }
}

function readAll() {
  try {
    return fs.readFileSync(FILE, 'utf8');
  } catch (e) {
    return '';
  }
}

function json(res, code, obj) {
  const body = JSON.stringify(obj);
  res.writeHead(code, {
    'Content-Type': 'application/json; charset=utf-8',
    'Access-Control-Allow-Origin': '*',
    'Access-Control-Allow-Headers': 'Content-Type, X-Dev-Token, X-Filename, X-Device-Info',
    'Access-Control-Allow-Methods': 'GET, POST, OPTIONS'
  });
  res.end(body);
}

/** 读一个 JSON body（限长）。 */
function readJsonBody(req, res, cb) {
  let body = '';
  let aborted = false;
  req.on('data', (c) => {
    if (aborted) return;
    body += c;
    if (body.length > MAX_BODY) {
      aborted = true;
      json(res, 413, { ok: false, error: 'too large' });
      req.destroy();
    }
  });
  req.on('end', () => {
    if (aborted) return;
    let parsed = null;
    try {
      parsed = JSON.parse(body);
    } catch (e) {
      parsed = null;
    }
    cb(parsed, body);
  });
}

// ---------- 路由 ----------
const server = http.createServer((req, res) => {
  const rawUrl = req.url || '/';
  const url = rawUrl.split('?')[0];

  if (req.method === 'OPTIONS') {
    res.writeHead(204, {
      'Access-Control-Allow-Origin': '*',
      'Access-Control-Allow-Headers': 'Content-Type, X-Dev-Token, X-Filename, X-Device-Info',
      'Access-Control-Allow-Methods': 'GET, POST, OPTIONS'
    });
    res.end();
    return;
  }

  // ---- 开发者通道：口令换 token ----
  if (req.method === 'POST' && url === '/devauth') {
    readJsonBody(req, res, (parsed) => {
      const code = parsed && parsed.code;
      if (!verifyCode(code)) {
        console.log('口令校验失败', new Date().toISOString(),
          'ip=' + ((req.socket && req.socket.remoteAddress) || ''));
        json(res, 403, { ok: false, error: '口令不正确或开发者通道未启用' });
        return;
      }
      const token = issueToken();
      console.log('开发者通道已解锁', new Date().toISOString(),
        'ip=' + ((req.socket && req.socket.remoteAddress) || ''));
      json(res, 200, {
        ok: true,
        token: token,
        expiresAt: new Date(Date.now() + TOKEN_TTL_MS).toISOString(),
        ttlSeconds: Math.floor(TOKEN_TTL_MS / 1000),
        maxUploadBytes: MAX_UPLOAD
      });
    });
    return;
  }

  // ---- 开发者通道：上传原始录像 ----
  if (req.method === 'POST' && url === '/upload') {
    const token = req.headers['x-dev-token'];
    if (!tokenValid(token)) {
      json(res, 403, { ok: false, error: '令牌无效或已过期，请重新验证口令' });
      req.resume(); // 把请求体丢掉，不要落盘
      return;
    }
    const t = TOKENS.get(token);
    t.uses++;

    const id = Date.now() + '-' + crypto.randomBytes(6).toString('hex');
    const name = safeName(req.headers['x-filename'] || 'video.mp4');
    const dest = path.join(UPLOAD_DIR, id + '-' + name);
    const ws = fs.createWriteStream(dest);
    let size = 0;
    let aborted = false;

    req.on('data', (c) => {
      if (aborted) return;
      size += c.length;
      if (size > MAX_UPLOAD) {
        aborted = true;
        try { ws.destroy(); } catch (e) { /* ignore */ }
        try { fs.unlinkSync(dest); } catch (e) { /* ignore */ }
        json(res, 413, { ok: false, error: '文件超过上限 ' + MAX_UPLOAD + ' 字节' });
        req.destroy();
        return;
      }
      ws.write(c);
    });

    req.on('error', () => {
      aborted = true;
      try { ws.destroy(); } catch (e) { /* ignore */ }
      try { fs.unlinkSync(dest); } catch (e) { /* ignore */ }
    });

    req.on('end', () => {
      if (aborted) return;
      ws.end(() => {
        const meta = {
          id: id,
          name: name,
          size: size,
          receivedAt: new Date().toISOString(),
          ua: req.headers['user-agent'] || '',
          ip: (req.socket && req.socket.remoteAddress) || '',
          deviceInfo: req.headers['x-device-info'] || ''
        };
        try {
          fs.appendFileSync(path.join(UPLOAD_DIR, 'index.jsonl'),
            JSON.stringify(meta) + '\n', 'utf8');
        } catch (e) {
          console.error('元数据写入失败', e && e.message);
        }
        console.log('收到原文件', meta.receivedAt, name, size + ' 字节');
        json(res, 200, { ok: true, id: id, name: name, size: size });
      });
    });
    return;
  }

  // ---- 开发者通道：文件列表 ----
  if (req.method === 'GET' && url === '/uploads') {
    const token = req.headers['x-dev-token'] || (req.url.split('token=')[1] || '').split('&')[0];
    if (!tokenValid(token)) {
      json(res, 403, { ok: false, error: '令牌无效或已过期' });
      return;
    }
    let text = '';
    try {
      text = fs.readFileSync(path.join(UPLOAD_DIR, 'index.jsonl'), 'utf8');
    } catch (e) {
      text = '';
    }
    const list = text.split('\n').filter(Boolean).map((l) => {
      try { return JSON.parse(l); } catch (e) { return null; }
    }).filter(Boolean).reverse();
    json(res, 200, { ok: true, count: list.length, files: list });
    return;
  }

  // ---- 开发者通道：下载文件 ----
  if (req.method === 'GET' && url.startsWith('/file/')) {
    const token = req.headers['x-dev-token'] || (req.url.split('token=')[1] || '').split('&')[0];
    if (!tokenValid(token)) {
      json(res, 403, { ok: false, error: '令牌无效或已过期' });
      return;
    }
    const id = url.slice('/file/'.length);
    if (!/^[0-9a-f-]+$/i.test(id)) {
      json(res, 400, { ok: false, error: 'bad id' });
      return;
    }
    let files = [];
    try {
      files = fs.readdirSync(UPLOAD_DIR);
    } catch (e) {
      files = [];
    }
    const hit = files.filter((f) => f.startsWith(id + '-'))[0];
    if (!hit) {
      json(res, 404, { ok: false, error: '文件不存在（沙箱实例被回收时文件会丢）' });
      return;
    }
    const full = path.join(UPLOAD_DIR, hit);
    let st = null;
    try { st = fs.statSync(full); } catch (e) { st = null; }
    if (!st) {
      json(res, 404, { ok: false, error: '文件不存在' });
      return;
    }
    res.writeHead(200, {
      'Content-Type': 'video/mp4',
      'Content-Length': st.size,
      // 文件名里可能有中文，而 HTTP 头只允许 ASCII —— 直接塞进去会让
      // writeHead 抛 ERR_INVALID_CHAR，连接当场断掉（下载方看到的是
      // "Failure in receiving network data"，而不是 404）。
      // 所以按 RFC 5987 给一份 ASCII 兜底名 + 一份 UTF-8 真名。
      'Content-Disposition': "attachment; filename=\""
        + (hit.replace(/^[^ ]*-/, '').replace(/[^\x20-\x7E]/g, '_').replace(/"/g, '') || 'video.mp4')
        + "\"; filename*=UTF-8''" + encodeURIComponent(hit.replace(/^[^ ]*-/, '')),
      'Access-Control-Allow-Origin': '*'
    });
    fs.createReadStream(full).pipe(res);
    return;
  }

  // ---- 原有：诊断报告 ----
  if (req.method === 'POST' && url === '/report') {
    let body = '';
    let aborted = false;
    req.on('data', (c) => {
      if (aborted) return;
      body += c;
      if (body.length > MAX_BODY) {
        aborted = true;
        res.writeHead(413, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({ ok: false, error: 'too large' }));
        req.destroy();
      }
    });
    req.on('end', () => {
      if (aborted) return;
      let parsed;
      try {
        parsed = JSON.parse(body);
      } catch (e) {
        parsed = { raw: body.slice(0, 20000) };
      }
      const rec = {
        receivedAt: new Date().toISOString(),
        ua: req.headers['user-agent'] || '',
        ip: (req.socket && req.socket.remoteAddress) || '',
        payload: parsed
      };
      append(rec);
      console.log('收到诊断报告', rec.receivedAt, 'length=' + body.length);
      res.writeHead(200, {
        'Content-Type': 'application/json',
        'Access-Control-Allow-Origin': '*'
      });
      res.end(JSON.stringify({ ok: true, receivedAt: rec.receivedAt }));
    });
    return;
  }

  // ---- 诊断报告列表：只给开发者看，必须带 token ----
  // App 端只 POST /report，从来不 GET /reports，所以这里加锁不影响普通用户。
  // 但这个服务部署在公网上，如果不锁，任何人都能把所有用户回传的
  // 设备型号/指纹/崩溃堆栈全拉走。
  if (req.method === 'GET' && url === '/reports') {
    const token = req.headers['x-dev-token'] || (req.url.split('token=')[1] || '').split('&')[0];
    if (!tokenValid(token)) {
      json(res, 403, { ok: false, error: '令牌无效或已过期，请在开发者通道里解锁后查看' });
      return;
    }
    const text = readAll();
    res.writeHead(200, {
      'Content-Type': 'application/json; charset=utf-8',
      'Access-Control-Allow-Origin': '*'
    });
    res.end(text);
    return;
  }

  // ---- 根路径：只回服务基本信息，不回报告内容 ----
  if (req.method === 'GET' && url === '/') {
    json(res, 200, {
      ok: true,
      service: '画胶相机 · 诊断接收端',
      endpoints: {
        report: 'POST /report（App 回传诊断报告）',
        reports: 'GET /reports（需开发者 token）',
        devauth: 'POST /devauth（口令换 token）',
        upload: 'POST /upload（需开发者 token）',
        uploads: 'GET /uploads（需开发者 token）',
        health: 'GET /health'
      },
      devChannel: !!SECRET
    });
    return;
  }

  if (req.method === 'GET' && url === '/health') {
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({
      ok: true,
      uptime: process.uptime(),
      devChannel: !!SECRET,
      uploadDir: UPLOAD_DIR
    }));
    return;
  }

  res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
  res.end('not found');
});

server.listen(PORT, '0.0.0.0', () => {
  console.log('诊断接收端已启动，端口 ' + PORT);
  console.log('开发者通道：' + (SECRET ? '已启用' : '未启用（缺少 dev-secret.json）'));
  console.log('上传目录：' + UPLOAD_DIR);
});
