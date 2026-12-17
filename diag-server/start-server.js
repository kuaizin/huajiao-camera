// 开发者服务启动器（由 start-dev-server.bat 调用）。
//
// 为什么单独一个 js：Windows 的 cmd.exe 读取 .bat 文件时始终按系统 ANSI 代码页
// （中文 Windows 是 GBK/936）解析，UTF-8 的中文会被拆成乱码字节，
// 甚至把行首的命令吃掉（报 "xxx 不是内部或外部命令"）。
// chcp 65001 只改控制台输出编码，改不了 cmd 读 bat 文件的编码。
// 所以规则是：bat 里只留 ASCII，所有中文提示都从这里（node，UTF-8 安全）打印。

const { spawn } = require('child_process');
const http = require('http');
const path = require('path');
const os = require('os');
const fs = require('fs');

const PORT = 8730;
const DIR = __dirname;

// ---------- 本机局域网地址 ----------
function lanAddresses() {
  const out = [];
  const nets = os.networkInterfaces();
  for (const name of Object.keys(nets)) {
    for (const ni of nets[name] || []) {
      if (ni.family !== 'IPv4' && ni.family !== 4) continue;
      if (ni.internal) continue;
      if (ni.address.startsWith('169.254.')) continue;      // APIPA
      if (ni.address.startsWith('198.18.') || ni.address.startsWith('198.19.')) continue; // 代理/虚拟网卡保留段
      out.push(ni.address);
    }
  }
  const rank = (ip) => {
    if (ip.startsWith('192.168.')) return 0;
    if (ip.startsWith('10.')) return 1;
    if (/^172\.(1[6-9]|2\d|3[01])\./.test(ip)) return 2;
    return 3;
  };
  return out.sort((a, b) => rank(a) - rank(b));
}

function showAddresses() {
  const ips = lanAddresses();
  if (!ips.length) {
    console.log('   （没探测到局域网地址，请确认这台电脑连着 WiFi 或网线）');
    return;
  }
  console.log('   本机局域网地址（手机填其中一个）：');
  for (const ip of ips) console.log('     http://' + ip + ':' + PORT);
}

function openUploads() {
  const dir = path.join(DIR, 'uploads');
  if (!fs.existsSync(dir)) fs.mkdirSync(dir, { recursive: true });
  try {
    // start 会立即返回；explorer.exe 有时会把批处理卡住，所以用 start 壳一层
    spawn('cmd', ['/c', 'start', '""', dir], { detached: true, stdio: 'ignore' }).unref();
  } catch (e) {
    /* 打开目录失败无所谓，不影响服务 */
  }
}

// ---------- 端口占用检测 ----------
function portInUse() {
  return new Promise((resolve) => {
    const req = http.get({ host: '127.0.0.1', port: PORT, path: '/health', timeout: 1500 }, (res) => {
      res.resume();
      resolve(true);
    });
    req.on('error', () => resolve(false));
    req.on('timeout', () => { req.destroy(); resolve(false); });
  });
}

(async function main() {
  const busy = await portInUse();
  if (busy) {
    console.log('');
    console.log('   ============================================');
    console.log('    画胶相机 开发者服务');
    console.log('   ============================================');
    console.log('');
    console.log('   [提示] 端口 ' + PORT + ' 已经有服务在跑了（多半是你之前开过的那个窗口）。');
    console.log('   不用重复启动，直接用手机试就行：');
    console.log('');
    showAddresses();
    console.log('');
    console.log('   收上来的原文件在这个目录：');
    console.log('     ' + path.join(DIR, 'uploads'));
    console.log('');
    openUploads();
    console.log('   已帮你打开该目录。关闭本窗口不会影响已经在跑的服务。');
    console.log('');
    return;
  }

  console.log('');
  console.log('   ============================================');
  console.log('    画胶相机 开发者服务（局域网直传）');
  console.log('   ============================================');
  console.log('');
  console.log('   手机和这台电脑要连同一个 WiFi。');
  console.log('   App 里「诊断与回传 -> 开发者通道」填下面这个地址：');
  console.log('');
  showAddresses();
  console.log('');
  console.log('   收上来的原文件在这个目录下：');
  console.log('     ' + path.join(DIR, 'uploads'));
  console.log('');
  console.log('   第一次运行时，Windows 可能弹出防火墙询问，');
  console.log('   一定要选「允许访问」（否则手机连不上）。');
  console.log('');
  console.log('   -------------------------------------------');
  console.log('   关闭本窗口即停止服务。');
  console.log('');

  const child = spawn(process.execPath, [path.join(DIR, 'server.js')], { stdio: 'inherit' });
  child.on('exit', (code) => {
    console.log('');
    console.log('   服务已停止。' + (code ? '（退出码 ' + code + '）' : ''));
    process.exit(code || 0);
  });
})();
