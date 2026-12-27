package com.babyplayer.remote

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 局域网遥控服务：在平板 / 电脑上开一个极简 HTTP 服务。
 * 手机连同一个 Wi-Fi 后，用浏览器打开 http://设备IP:端口 就能遥控播放。
 *
 * 纯 JDK 实现（ServerSocket），不依赖 Android 或任何第三方库。
 *
 * 路由：
 *   GET  /                 手机遥控页面（HTML）
 *   GET  /api/ping         设备信息（无需遥控码）
 *   GET  /api/state        当前播放状态（需要遥控码）
 *   POST /api/command      发送遥控命令（需要遥控码）
 *        body: {"action":"next","value":0} 或 query: ?action=next&value=0
 */
class LanRemoteServer(
    private val preferredPort: Int = DEFAULT_PORT,
    private val codeProvider: () -> String,
    private val stateProvider: () -> RemoteState,
    private val commandSink: (RemoteCommand) -> Boolean,
    private val deviceNameProvider: (() -> String)? = null,
) {
    /** 本次服务实例的唯一标识，用于局域网自动发现时区分设备 / 排除自己。 */
    val instanceId: String = UUID.randomUUID().toString()

    @Volatile
    var running: Boolean = false
        private set

    @Volatile
    var actualPort: Int = 0
        private set

    @Volatile
    var error: String? = null
        private set

    private val lock = Any()
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var workers: ExecutorService? = null
    private var discoverySocket: DatagramSocket? = null
    private var discoveryThread: Thread? = null

    fun start(): Boolean = synchronized(lock) {
        if (running) return true
        var lastError: Exception? = null
        for (port in preferredPort until preferredPort + PORT_ATTEMPTS) {
            val socket = ServerSocket()
            try {
                socket.reuseAddress = true
                socket.bind(InetSocketAddress("0.0.0.0", port), 32)
                serverSocket = socket
                actualPort = port
                running = true
                error = null
                workers = Executors.newCachedThreadPool { r ->
                    Thread(r, "babyplayer-remote-worker").apply { isDaemon = true }
                }
                acceptThread = Thread({ acceptLoop(socket) }, "babyplayer-remote-accept").apply {
                    isDaemon = true
                    start()
                }
                startDiscovery()
                return true
            } catch (e: Exception) {
                lastError = e
                runCatching { socket.close() }
            }
        }
        error = "无法启动遥控服务（端口 $preferredPort 起被占用）：${lastError?.message ?: "未知错误"}"
        running = false
        actualPort = 0
        false
    }

    fun stop() = synchronized(lock) {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { discoverySocket?.close() }
        discoverySocket = null
        discoveryThread = null
        runCatching { workers?.shutdownNow() }
        workers = null
        acceptThread = null
        actualPort = 0
    }

    /** 启动 UDP 广播应答：同一 Wi-Fi 下的 App 发来探测包时回复设备名和 HTTP 端口。 */
    private fun startDiscovery() {
        val socket = bindDiscoverySocket() ?: return
        discoverySocket = socket
        discoveryThread = Thread({ discoveryLoop(socket) }, "babyplayer-remote-discovery").apply {
            isDaemon = true
            start()
        }
    }

    /** 绑定发现端口：先试端口复用，再试独占绑定；都失败只影响自动发现，不影响遥控。 */
    private fun bindDiscoverySocket(): DatagramSocket? {
        runCatching {
            return DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(LanDiscovery.DISCOVERY_PORT))
            }
        }
        return runCatching {
            DatagramSocket(LanDiscovery.DISCOVERY_PORT).apply { broadcast = true }
        }.getOrNull()
    }

    private fun discoveryLoop(socket: DatagramSocket) {
        val buf = ByteArray(512)
        while (running && !socket.isClosed) {
            val packet = DatagramPacket(buf, buf.size)
            try {
                socket.receive(packet)
            } catch (_: Exception) {
                if (!running || socket.isClosed) break else continue
            }
            val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8).trim()
            if (text != LanDiscovery.PROBE) continue
            val name = deviceNameProvider?.invoke()?.takeIf { it.isNotBlank() }
                ?: stateProvider().deviceName.takeIf { it.isNotBlank() }
                ?: "宝宝播放器"
            val response = LanDiscovery.responseJson(name, actualPort, instanceId)
                .toByteArray(Charsets.UTF_8)
            runCatching {
                socket.send(DatagramPacket(response, response.size, packet.address, packet.port))
            }
        }
    }

    private fun acceptLoop(server: ServerSocket) {
        while (running && !server.isClosed) {
            val client = try {
                server.accept()
            } catch (_: Exception) {
                if (!running) break else continue
            }
            val pool = workers
            if (pool == null) {
                runCatching { client.close() }
                break
            }
            runCatching {
                pool.submit {
                    try {
                        handle(client)
                    } catch (_: Exception) {
                        // 单个请求出错不影响服务
                    } finally {
                        runCatching { client.close() }
                    }
                }
            }
        }
    }

    private data class Request(
        val method: String,
        val target: String,
        val headers: Map<String, String>,
        val body: ByteArray,
    )

    private fun handle(client: Socket) {
        client.soTimeout = 5_000
        val input = BufferedInputStream(client.getInputStream())
        val request = readRequest(input) ?: return
        val out = client.getOutputStream()
        val qIndex = request.target.indexOf('?')
        val path = if (qIndex >= 0) request.target.substring(0, qIndex) else request.target
        val query = parseQuery(if (qIndex >= 0) request.target.substring(qIndex + 1) else "")
        when {
            request.method == "GET" && (path == "/" || path == "/index.html") -> {
                respond(out, 200, "text/html; charset=utf-8", remotePageHtml().toByteArray(Charsets.UTF_8))
            }

            request.method == "GET" && path == "/favicon.ico" -> {
                respond(out, 204, "image/x-icon", ByteArray(0))
            }

            request.method == "GET" && path == "/api/ping" -> {
                val name = stateProvider().deviceName
                respondJson(
                    out,
                    200,
                    "{\"ok\":true,\"app\":\"BabyPlayer\",\"name\":\"${jsonEscape(name)}\"," +
                        "\"port\":$actualPort,\"id\":\"${jsonEscape(instanceId)}\"}",
                )
            }

            path == "/api/state" && (request.method == "GET" || request.method == "POST") -> {
                if (!authorized(query, request.headers)) {
                    respondJson(out, 401, UNAUTHORIZED_JSON)
                    return
                }
                respondJson(out, 200, stateProvider().toJson())
            }

            request.method == "POST" && path == "/api/command" -> {
                if (!authorized(query, request.headers)) {
                    respondJson(out, 401, UNAUTHORIZED_JSON)
                    return
                }
                val bodyText = request.body.toString(Charsets.UTF_8)
                val action = query["action"]
                    ?: ACTION_RE.find(bodyText)?.groupValues?.getOrNull(1)
                    ?: ""
                val valueText = query["value"]
                    ?: VALUE_RE.find(bodyText)?.groupValues?.getOrNull(1)
                val value = valueText?.toIntOrNull()
                if (action !in RemoteCommand.ALL) {
                    respondJson(out, 400, "{\"ok\":false,\"error\":\"未知命令\"}")
                    return
                }
                if (!commandSink(RemoteCommand(action, value))) {
                    respondJson(out, 409, "{\"ok\":false,\"error\":\"设备当前没有在播放，请先在设备上打开动画\"}")
                    return
                }
                respondJson(out, 200, stateProvider().toJson())
            }

            else -> respondJson(out, 404, "{\"ok\":false,\"error\":\"not found\"}")
        }
    }

    private fun authorized(query: Map<String, String>, headers: Map<String, String>): Boolean {
        val expected = codeProvider().trim()
        if (expected.isEmpty()) return true
        val provided = query["code"] ?: headers["x-remote-code"] ?: return false
        return provided.trim() == expected
    }

    private fun parseQuery(raw: String): Map<String, String> {
        if (raw.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        raw.split('&').forEach { pair ->
            if (pair.isEmpty()) return@forEach
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            val value = if (idx >= 0) pair.substring(idx + 1) else ""
            runCatching {
                result[URLDecoder.decode(key, "UTF-8")] = URLDecoder.decode(value, "UTF-8")
            }
        }
        return result
    }

    private fun readRequest(input: BufferedInputStream): Request? {
        val head = ByteArrayOutputStream()
        var matched = 0
        while (true) {
            val b = input.read()
            if (b < 0) return null
            head.write(b)
            matched = when {
                matched == 0 && b == '\r'.code -> 1
                matched == 1 && b == '\n'.code -> 2
                matched == 2 && b == '\r'.code -> 3
                matched == 3 && b == '\n'.code -> 4
                b == '\r'.code -> 1
                else -> 0
            }
            if (matched == 4) break
            if (head.size() > 32 * 1024) return null
        }
        val lines = head.toString(Charsets.ISO_8859_1.name()).split("\r\n")
        val first = lines.firstOrNull()?.split(" ") ?: return null
        if (first.size < 2) return null
        val headers = LinkedHashMap<String, String>()
        for (line in lines.drop(1)) {
            val idx = line.indexOf(':')
            if (idx > 0) {
                headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
        }
        val length = (headers["content-length"]?.toIntOrNull() ?: 0).coerceIn(0, MAX_BODY_BYTES)
        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(body, read, length - read)
            if (n < 0) break
            read += n
        }
        return Request(
            method = first[0].uppercase(),
            target = first[1],
            headers = headers,
            body = if (read == length) body else body.copyOf(read),
        )
    }

    private fun respondJson(out: OutputStream, status: Int, json: String) {
        respond(out, status, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
    }

    private fun respond(out: OutputStream, status: Int, contentType: String, body: ByteArray) {
        val reason = when (status) {
            200 -> "OK"
            204 -> "No Content"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            409 -> "Conflict"
            else -> "OK"
        }
        val header = "HTTP/1.1 $status $reason\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.ISO_8859_1))
        if (body.isNotEmpty()) out.write(body)
        out.flush()
    }

    companion object {
        const val DEFAULT_PORT = 8765
        private const val PORT_ATTEMPTS = 6
        private const val MAX_BODY_BYTES = 64 * 1024
        private const val UNAUTHORIZED_JSON = "{\"ok\":false,\"error\":\"遥控码不正确\"}"
        private val ACTION_RE = Regex("\"action\"\\s*:\\s*\"([^\"]*)\"")
        private val VALUE_RE = Regex("\"value\"\\s*:\\s*(-?\\d+)")
    }
}

/** 手机端遥控页面：内嵌在服务里，不依赖外网任何资源。 */
fun remotePageHtml(): String = REMOTE_PAGE_HTML

private const val REMOTE_PAGE_HTML = """<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="theme-color" content="#FFF3DC">
<title>宝宝播放器 · 手机遥控</title>
<style>
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
html,body{margin:0;min-height:100%}
body{font-family:-apple-system,BlinkMacSystemFont,"PingFang SC","Microsoft YaHei",sans-serif;
background:linear-gradient(160deg,#FFF3DC,#FFE3EC);color:#4E342E;display:flex;flex-direction:column;
min-height:100vh;user-select:none;padding-bottom:env(safe-area-inset-bottom)}
header{padding:16px 18px 4px;display:flex;justify-content:space-between;align-items:center;max-width:520px;width:100%;margin:0 auto}
.brand{font-weight:800;font-size:17px}
.status{font-size:12px;padding:5px 11px;border-radius:999px;background:#fff;box-shadow:0 1px 4px rgba(93,64,55,.12);display:flex;align-items:center;gap:6px}
.dot{width:8px;height:8px;border-radius:50%;background:#bbb}
.dot.on{background:#4DB6AC}
.dot.off{background:#E57373}
main{flex:1;display:flex;flex-direction:column;gap:14px;padding:8px 16px 26px;max-width:520px;width:100%;margin:0 auto}
main.offline{opacity:.45;pointer-events:none}
.card{background:rgba(255,255,255,.92);border-radius:22px;padding:18px;box-shadow:0 4px 16px rgba(93,64,55,.10)}
.title{font-size:18px;font-weight:800;line-height:1.35;word-break:break-all;min-height:24px}
.meta{font-size:13px;color:#8D6E63;margin-top:6px}
.controls{display:flex;align-items:center;justify-content:center;gap:22px;padding:4px 0}
.btn{border:none;border-radius:50%;background:#FFF7EF;color:#5D4037;display:flex;align-items:center;justify-content:center;
box-shadow:0 2px 8px rgba(93,64,55,.14);cursor:pointer;transition:transform .08s;width:60px;height:60px;padding:0}
.btn:active{transform:scale(.93)}
.btn svg{width:28px;height:28px;fill:currentColor;display:block}
.btn.play{width:88px;height:88px;background:#FF8A3D;color:#fff;box-shadow:0 6px 18px rgba(255,138,61,.42)}
.btn.play svg{width:40px;height:40px}
.btn.small{width:46px;height:46px;flex:none}
.btn.small svg{width:20px;height:20px}
.row{display:flex;align-items:center;gap:10px}
.seekrow{display:flex;align-items:center;gap:10px;margin-top:14px;font-size:12px;color:#8D6E63;font-variant-numeric:tabular-nums}
.seekrow span{width:42px;text-align:center;flex:none}
input[type=range]{-webkit-appearance:none;appearance:none;width:100%;height:6px;border-radius:999px;background:#FFE0B2;outline:none;margin:0}
input[type=range]::-webkit-slider-thumb{-webkit-appearance:none;width:24px;height:24px;border-radius:50%;background:#FF8A3D;border:3px solid #fff;box-shadow:0 2px 6px rgba(93,64,55,.25);cursor:pointer}
input[type=range]::-moz-range-thumb{width:18px;height:18px;border-radius:50%;background:#FF8A3D;border:3px solid #fff;cursor:pointer}
.extras{display:flex;gap:10px;justify-content:center;flex-wrap:wrap;margin-top:16px}
.pill{border:none;background:#FFF7EF;color:#5D4037;border-radius:999px;padding:11px 16px;font-size:13px;font-weight:600;box-shadow:0 2px 8px rgba(93,64,55,.10);cursor:pointer}
.pill:active{transform:scale(.96)}
.pill.on{background:#FF8A3D;color:#fff;box-shadow:0 4px 12px rgba(255,138,61,.38)}
.volval{font-size:14px;font-weight:700;min-width:48px;text-align:right;font-variant-numeric:tabular-nums}
.hint{font-size:12px;color:#8D6E63;margin-top:10px}
.gate{position:fixed;inset:0;background:linear-gradient(160deg,#FFF3DC,#FFE3EC);display:none;align-items:center;justify-content:center;padding:24px;z-index:10}
.gate.show{display:flex}
.gate .box{background:#fff;border-radius:24px;padding:26px 22px;width:100%;max-width:340px;text-align:center;box-shadow:0 10px 30px rgba(93,64,55,.16)}
.gate h2{margin:0 0 8px;font-size:19px}
.gate p{margin:0 0 16px;font-size:13px;color:#8D6E63;line-height:1.6}
.gate input{width:100%;font-size:26px;letter-spacing:10px;text-align:center;padding:12px;border-radius:14px;border:2px solid #FFE0B2;outline:none;color:#5D4037;background:#FFF7EF}
.gate button{margin-top:14px;width:100%;border:none;border-radius:14px;background:#FF8A3D;color:#fff;font-size:16px;font-weight:700;padding:13px;cursor:pointer}
.gate .err{color:#D84315;font-size:12px;margin-top:10px;min-height:16px}
</style>
</head>
<body>
<header>
  <div class="brand">宝宝播放器 · 手机遥控</div>
  <div class="status"><span id="dot" class="dot"></span><span id="statusText">连接中…</span></div>
</header>
<main id="app">
  <div class="card">
    <div id="title" class="title">等待设备播放…</div>
    <div id="meta" class="meta">请在设备上打开动画，然后回到这里</div>
    <div class="seekrow">
      <span id="cur">00:00</span>
      <input id="seek" type="range" min="0" max="1000" value="0" step="1" aria-label="播放进度">
      <span id="dur">00:00</span>
    </div>
  </div>
  <div class="card">
    <div class="controls">
      <button class="btn" id="prev" aria-label="上一个">
        <svg viewBox="0 0 24 24"><path d="M6 6h2v12H6V6zm3.5 6l8.5 6V6l-8.5 6z"/></svg>
      </button>
      <button class="btn play" id="play" aria-label="播放或暂停">
        <svg id="playIcon" viewBox="0 0 24 24"><path d="M8 5v14l11-7z"/></svg>
      </button>
      <button class="btn" id="next" aria-label="下一个">
        <svg viewBox="0 0 24 24"><path d="M16 6h2v12h-2V6zM6 18l8.5-6L6 6v12z"/></svg>
      </button>
    </div>
    <div class="extras">
      <button class="pill" id="back10">后退 10 秒</button>
      <button class="pill" id="replay">重新播放</button>
      <button class="pill" id="fwd10">前进 10 秒</button>
    </div>
    <div class="extras">
      <button class="pill" id="loopBtn">循环播放：关（点此切换）</button>
    </div>
  </div>
  <div class="card">
    <div class="row">
      <button class="btn small" id="voldown" aria-label="减小音量">
        <svg viewBox="0 0 24 24"><path d="M19 13H5v-2h14v2z"/></svg>
      </button>
      <input id="volume" type="range" min="0" max="100" value="50" step="1" aria-label="音量">
      <button class="btn small" id="volup" aria-label="增大音量">
        <svg viewBox="0 0 24 24"><path d="M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z"/></svg>
      </button>
    </div>
    <div class="row" style="justify-content:space-between;margin-top:10px">
      <span class="hint" style="margin:0">音量</span>
      <span class="volval" id="volval">50%</span>
    </div>
    <div class="hint" id="volhint"></div>
  </div>
</main>
<div class="gate" id="gate">
  <div class="box">
    <h2>输入遥控码</h2>
    <p>在设备「家长设置 → 局域网遥控」里可以看到 4 位遥控码。</p>
    <input id="codeInput" inputmode="numeric" maxlength="6" autocomplete="off" placeholder="••••">
    <button id="gateBtn">连接</button>
    <div class="err" id="gateErr"></div>
  </div>
</div>
<script>
(function(){
  var code = '';
  try {
    var params = new URLSearchParams(location.search);
    code = params.get('code') || localStorage.getItem('babyplayer_remote_code') || '';
  } catch (e) { code = ''; }

  var state = { active:false, playing:false, title:'', index:0, total:0, positionMs:0, durationMs:0,
                volumePercent:50, volumeLimitPercent:100, muted:false, deviceName:'', loop:false, loopMode:0 };
  var draggingSeek = false, draggingVol = false, seekPreview = 0, volPreview = 50;
  var holdSeekUntil = 0, holdVolUntil = 0, lastLiveSeek = 0, lastLiveVol = 0;
  var failCount = 0, pollTimer = null;

  function qs(id) { return document.getElementById(id); }
  function pad(n) { return n < 10 ? '0' + n : '' + n; }
  function fmt(ms) {
    if (!ms || ms < 0) ms = 0;
    var total = Math.floor(ms / 1000);
    var h = Math.floor(total / 3600);
    var m = Math.floor((total % 3600) / 60);
    var s = total % 60;
    if (h > 0) return h + ':' + pad(m) + ':' + pad(s);
    return pad(m) + ':' + pad(s);
  }
  function setStatus(cls, text) {
    qs('dot').className = 'dot ' + cls;
    qs('statusText').textContent = text;
  }
  function showGate(msg) {
    qs('gate').classList.add('show');
    qs('gateErr').textContent = msg || '';
    try { qs('codeInput').focus(); } catch (e) {}
  }
  function hideGate() { qs('gate').classList.remove('show'); }

  function request(path, opts) {
    var url = path + (path.indexOf('?') >= 0 ? '&' : '?') + 'code=' + encodeURIComponent(code);
    var options = opts || {};
    options.headers = options.headers || {};
    options.headers['X-Remote-Code'] = code;
    return fetch(url, options).then(function(res){
      return res.json().catch(function(){ return {ok:false, error:'响应异常'}; }).then(function(data){
        if (res.status === 401) { showGate(data.error || '遥控码不正确'); throw new Error('unauthorized'); }
        return data;
      });
    });
  }

  function loadState() {
    if (!code) { showGate(''); return; }
    request('/api/state').then(function(data){
      if (!data.ok) return;
      state = data;
      failCount = 0;
      hideGate();
      setStatus('on', '已连接');
      render();
    }).catch(function(err){
      if (err && err.message === 'unauthorized') return;
      failCount++;
      setStatus('off', failCount > 2 ? '连接断开' : '重连中…');
    });
  }

  function render() {
    qs('app').className = state.active ? '' : 'offline';
    qs('title').textContent = state.active ? (state.title || '正在播放') : '设备当前没有在播放';
    if (state.active) {
      var status = state.playing ? '正在播放' : '已暂停';
      qs('meta').textContent = '第 ' + state.index + ' / ' + state.total + ' 个 · ' + status;
    } else {
      qs('meta').textContent = '请在设备上打开动画，然后回到这里';
    }
    qs('playIcon').innerHTML = state.playing
      ? '<path d="M7 5h4v14H7V5zm6 0h4v14h-4V5z"/>'
      : '<path d="M8 5v14l11-7z"/>';
    var dur = state.durationMs || 0;
    qs('dur').textContent = fmt(dur);
    qs('loopBtn').textContent = state.loopMode === 1 ? '循环播放：单集循环'
      : (state.loopMode === 2 || state.loop) ? '循环播放：列表循环'
      : '循环播放：关（点此切换）';
    qs('loopBtn').className = (state.loopMode > 0 || state.loop) ? 'pill on' : 'pill';
    if (!draggingSeek && Date.now() >= holdSeekUntil) {
      var pos = state.positionMs || 0;
      qs('seek').value = dur > 0 ? Math.round(pos * 1000 / dur) : 0;
      qs('cur').textContent = fmt(pos);
    }
    var limit = state.volumeLimitPercent || 100;
    qs('volhint').textContent = '设备音量上限 ' + limit + '%（护耳设置），遥控不会超过上限。';
    if (!draggingVol && Date.now() >= holdVolUntil) {
      var vol = state.volumePercent || 0;
      qs('volume').value = vol;
      qs('volval').textContent = vol + '%';
    }
  }

  function send(action, value, quiet) {
    if (!code) { showGate(''); return; }
    var payload = { action: action };
    if (typeof value === 'number') payload.value = value;
    request('/api/command', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    }).then(function(data){
      if (data && data.ok === false && data.error) {
        qs('meta').textContent = data.error;
      }
      if (!quiet) setTimeout(loadState, 120);
    }).catch(function(err){
      if (err && err.message === 'unauthorized') return;
      setStatus('off', '连接断开');
    });
  }

  qs('play').addEventListener('click', function(){
    send(state.playing ? 'pause' : 'play');
  });
  qs('prev').addEventListener('click', function(){ send('prev'); });
  qs('next').addEventListener('click', function(){ send('next'); });
  qs('back10').addEventListener('click', function(){ send('seek_back', 10000); });
  qs('fwd10').addEventListener('click', function(){ send('seek_forward', 10000); });
  qs('replay').addEventListener('click', function(){ send('replay'); });
  qs('voldown').addEventListener('click', function(){ send('volume_down'); });
  qs('volup').addEventListener('click', function(){ send('volume_up'); });
  qs('loopBtn').addEventListener('click', function(){ send('cycle_loop'); });

  var seekEl = qs('seek');
  seekEl.addEventListener('input', function(){
    draggingSeek = true;
    seekPreview = parseInt(seekEl.value, 10) || 0;
    var dur = state.durationMs || 0;
    qs('cur').textContent = fmt(seekPreview * dur / 1000);
    var now = Date.now();
    if (dur > 0 && now - lastLiveSeek >= 120) {
      lastLiveSeek = now;
      holdSeekUntil = now + 700;
      send('seek_to', Math.round(seekPreview * dur / 1000), true);
    }
  });
  seekEl.addEventListener('change', function(){
    draggingSeek = false;
    seekPreview = parseInt(seekEl.value, 10) || 0;
    var dur = state.durationMs || 0;
    holdSeekUntil = Date.now() + 900;
    if (dur > 0) send('seek_to', Math.round(seekPreview * dur / 1000));
  });

  var volEl = qs('volume');
  volEl.addEventListener('input', function(){
    draggingVol = true;
    volPreview = parseInt(volEl.value, 10) || 0;
    qs('volval').textContent = volPreview + '%';
    var now = Date.now();
    if (now - lastLiveVol >= 100) {
      lastLiveVol = now;
      holdVolUntil = now + 600;
      send('set_volume', volPreview, true);
    }
  });
  volEl.addEventListener('change', function(){
    draggingVol = false;
    volPreview = parseInt(volEl.value, 10) || 0;
    holdVolUntil = Date.now() + 800;
    send('set_volume', volPreview);
  });

  qs('gateBtn').addEventListener('click', function(){
    var value = (qs('codeInput').value || '').trim();
    if (!value) { qs('gateErr').textContent = '请输入遥控码'; return; }
    code = value;
    try { localStorage.setItem('babyplayer_remote_code', code); } catch (e) {}
    request('/api/state').then(function(data){
      if (data.ok) {
        state = data;
        hideGate();
        setStatus('on', '已连接');
        render();
        startPolling();
      } else {
        qs('gateErr').textContent = data.error || '连接失败';
      }
    }).catch(function(err){
      if (!(err && err.message === 'unauthorized')) qs('gateErr').textContent = '连接失败，请确认手机和设备在同一个 Wi-Fi';
    });
  });
  qs('codeInput').addEventListener('keydown', function(e){
    if (e.key === 'Enter') qs('gateBtn').click();
  });

  function startPolling() {
    if (pollTimer) clearInterval(pollTimer);
    pollTimer = setInterval(loadState, 1000);
  }

  document.addEventListener('visibilitychange', function(){
    if (!document.hidden) loadState();
  });

  if (code) {
    loadState();
    startPolling();
  } else {
    showGate('');
  }
})();
</script>
</body>
</html>
"""
