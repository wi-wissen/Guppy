"""Small browsers from F-Droid on Android System WebView: can a device owner block addresses in them, and what can they do."""
import base64, http.server, json, os, pathlib, re, subprocess, sys, threading, time, urllib.request, websocket
APP = "io.github.wi_wissen.goldfish"; BRAVE = "com.brave.browser"; CHROME = "com.android.chrome"
SDK = pathlib.Path(os.environ["ANDROID_HOME"])
AAPT = max(SDK.glob("build-tools/*/aapt2"), key=lambda q: [int(x) for x in re.findall(r"\d+", str(q.relative_to(SDK)))])
def adb(*a, t=600):
    try: return subprocess.run(["adb", *map(str, a)], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=t).stdout.decode(errors="replace").replace("\r", "")
    except subprocess.TimeoutExpired: return "(timeout)"
sh = lambda c, t=90: adb("shell", c, t=t)
say = lambda *a: print(*a, flush=True)
hits, cookies, ads = [], [], {}
AD = {"doubleclick": "https://securepubads.g.doubleclick.net/tag/js/gpt.js", "googlesyndication": "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js",
      "control": "https://ajax.googleapis.com/ajax/libs/jquery/3.7.1/jquery.min.js"}
class Site(http.server.BaseHTTPRequestHandler):
    def log_message(self, *_): pass
    def do_GET(self):
        hits.append(self.path)
        if self.path.startswith("/report?"):
            k, v = self.path[8:].split("="); ads[k] = v
        if self.path.startswith("/allowed"): cookies.append(self.headers.get("Cookie"))
        body = f"<title>page {self.path}</title><h1>Hello</h1>"
        if self.path.startswith("/upload"):
            body = '<title>up</title><style>label{position:fixed;inset:0;background:#fc0}</style><label>UP<input type=file onchange="fetch(\'/report?file=\'+encodeURIComponent(this.files[0].name))"></label>'
        if self.path.startswith("/save"):
            body = '<title>save</title><style>a{position:fixed;inset:0;background:#0cf}</style><a href="/paper.pdf" download>SAVE</a>'
        if self.path.startswith("/camera"):
            body = '<title>cam</title><script>navigator.mediaDevices?navigator.mediaDevices.getUserMedia({audio:true,video:true}).then(()=>fetch("/report?media=ok"),e=>fetch("/report?media="+e.name)):fetch("/report?media=insecure")</script>camera'
        if self.path.startswith("/print"):
            body = '<title>print</title><style>button{position:fixed;inset:0;width:100%}</style><button onclick="fetch(\'/report?print=\'+typeof window.print);window.print()">PRINT</button>'
        if self.path.startswith("/paper.pdf"):
            self.send_response(200); self.send_header("Content-Type", "application/pdf"); self.send_header("Content-Disposition", "attachment; filename=paper.pdf"); self.end_headers(); return self.wfile.write(b"%PDF-1.4 " + b"x" * 5000)
        if self.path.startswith("/ads"):
            body += "".join(f'<script src="{u}" onload="fetch(\'/report?{k}=loaded\')" onerror="fetch(\'/report?{k}=blocked\')"></script>' for k, u in AD.items())
        self.send_response(200); self.send_header("Content-Type", "text/html"); self.send_header("Set-Cookie", "pupil=mia; Max-Age=99999"); self.end_headers(); self.wfile.write(body.encode())
threading.Thread(target=http.server.ThreadingHTTPServer(("0.0.0.0", 8800), Site).serve_forever, daemon=True).start()
HOST = "http://localhost:8800"
def restrict(package, values):
    say("restrict", package, sh(f"am broadcast -n {APP}/.E2eAppsReceiver --es do restrict --es package {package} --es values {base64.b64encode(json.dumps(values).encode()).decode()}").strip()[-60:])
def texts(only_enabled=False):
    sh("uiautomator dump /sdcard/u.xml"); x = sh("cat /sdcard/u.xml"); out = []
    for n in re.findall(r"<node [^>]*>", x):
        t = (re.search(r' text="([^"]+)"', n) or re.search(r' content-desc="([^"]+)"', n))
        if t: out.append(t[1][:70] + ("" if 'enabled="true"' in n else " (off)"))
    return out
def tap(pattern):
    sh("uiautomator dump /sdcard/u.xml"); x = sh("cat /sdcard/u.xml")
    for n in re.findall(r"<node [^>]*>", x):
        if re.search(pattern, n):
            a, b, c, d = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups()); sh(f"input tap {(a+c)//2} {(b+d)//2}"); time.sleep(2); return True
    return False
top = lambda: re.sub(r".*u0 | t\d+.*", "", sh("dumpsys activity activities | grep -E 'ResumedActivity' | head -1")).strip()
def go(package, path, wait=8):
    n = len(hits); sh(f"am start -a android.intent.action.VIEW -d '{HOST}{path}' {package}"); time.sleep(wait)
    return any(h == path for h in hits[n:])
class Page:
    """The developer tools of the browser over adb."""
    def __init__(self, package):
        socks = re.findall(r"@(\S*devtools_remote\S*)", sh("cat /proc/net/unix")); say("devtools sockets", sorted(set(socks)))
        name = "chrome_devtools_remote"; adb("forward", "tcp:9333", f"localabstract:{name}")
        self.base = "http://127.0.0.1:9333"
    def text(self, url, wait=6):
        try:
            r = urllib.request.Request(f"{self.base}/json/new?{url}", method="PUT"); t = json.load(urllib.request.urlopen(r, timeout=20))
            time.sleep(wait); ws = websocket.create_connection(t["webSocketDebuggerUrl"], timeout=20, suppress_origin=True)
            js = "(()=>{const w=n=>{let s='';if(n.nodeType==3)s+=n.textContent;if(n.shadowRoot)n.shadowRoot.childNodes.forEach(c=>s+=w(c));if(!['STYLE','SCRIPT'].includes(n.nodeName))n.childNodes.forEach(c=>s+=w(c));return s+' '};return document.title+' | '+location.href+' | '+w(document.documentElement)})()"
            ws.send(json.dumps({"id": 1, "method": "Runtime.evaluate", "params": {"expression": js, "returnByValue": True}}))
            while True:
                m = json.loads(ws.recv())
                if m.get("id") == 1: break
            ws.close(); urllib.request.urlopen(f"{self.base}/json/close/{t['id']}", timeout=10)
            return re.sub(r"\s+", " ", str(m["result"]["result"].get("value")))
        except Exception as e: return "no answer: " + repr(e)[:200]
def keys(package):
    path = sh(f"pm path {package}").split("package:")
    apks = [p.strip() for p in path if p.strip()]
    for i, p in enumerate(apks):
        adb("pull", p, f"/tmp/{package}{i}.apk")
        m = subprocess.run([AAPT, "dump", "xmltree", "--file", "AndroidManifest.xml", f"/tmp/{package}{i}.apk"], capture_output=True, text=True).stdout
        ref = re.search(r'APP_RESTRICTIONS"[^\n]*\n(?:[^\n]*\n)?[^\n]*resource\([^)]*\)=@(0x[0-9a-f]+)', m)
        if not ref: continue
        res = subprocess.run([AAPT, "dump", "resources", f"/tmp/{package}{i}.apk"], capture_output=True, text=True).stdout
        f = re.search(re.escape(ref[1]) + r"[^\n]*\n\s*\([^)]*\) \(file\) (\S+)", res)
        x = subprocess.run([AAPT, "dump", "xmltree", "--file", f[1], f"/tmp/{package}{i}.apk"], capture_output=True, text=True).stdout if f else ""
        return sorted(re.findall(r'key\([^)]*\)="([^"]+)"', x))
    return []
version = lambda p: re.search(r"versionName=(\S+)", sh(f"dumpsys package {p}") + " versionName=none")[1]
def menu(package):
    if not tap(r'resource-id="[^"]*:id/menu_button"'): return ["no menu button", *texts()[:40]]
    a = texts(); sh("input swipe 2200 1300 2200 500 400"); time.sleep(1); b = texts(); sh("input keyevent BACK"); return list(dict.fromkeys(a + b))

WEBVIEW = ["net.slions.fulguris.full.fdroid", "de.baumann.browser", "info.plateaukao.einkbro"]
def fetch(package):
    info = json.load(urllib.request.urlopen(f"https://f-droid.org/api/v1/packages/{package}", timeout=60)); code = info["suggestedVersionCode"]
    for v in [code] + sorted((p["versionCode"] for p in info["packages"]), reverse=True):
        try: data = urllib.request.urlopen(f"https://f-droid.org/repo/{package}_{v}.apk", timeout=300).read(); break
        except Exception as e: say("  ", package, v, repr(e))
    path = f"/tmp/{package}.apk"; open(path, "wb").write(data); return path, v, len(data)
def middle():
    w, h = map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1]); sh(f"input tap {w // 2} {h * 6 // 10}"); time.sleep(5)
def questions():
    last = None
    for _ in range(25):
        now = texts()[:12]
        if now != last: say("    asks:", now)
        last = now
        if not tap(r' (?:text|content-desc)="(?i:http://|done|finish|ok|accept|agree|got it|continue|allow|skip|next|close|start|while using the app|only this time|done|cancel|no thanks)"'): return
def quiet(package):
    for p in re.findall(r"(android\.permission\.\S+): granted=false", sh(f"dumpsys package {package}")): sh(f"pm grant {package} {p}")
def block(package, name, values):
    sh(f"am force-stop {package}"); restrict(package, values); go(package, f"/allowed-{name}", 12); questions(); open_ = go(package, f"/allowed-{name}2", 8)
    got = go(package, f"/blocked-{name}", 8); say(f"  {name}: allowed page opens {open_}, blocked page reaches the server: {got}; shows", texts()[:8]); return got
def small(package):
    path, code, size = fetch(package) if package in WEBVIEW else (os.environ["BRAVE_APK"], 0, os.path.getsize(os.environ["BRAVE_APK"])) if package == BRAVE else ("/tmp/c.apk", 0, 0)
    if package == CHROME: adb("pull", sh(f"pm path {CHROME}").split("package:")[1].strip(), path)
    b = subprocess.run([AAPT, "dump", "badging", path], capture_output=True, text=True).stdout
    say(f"\n===== {package} {code}, {size} bytes,", re.findall(r"(?:targetSdkVersion|minSdkVersion):'(\d+)'", b), "permissions:", [p.split(".")[-1] for p in re.findall(r"uses-permission: name='([^']+)'", b)])
    say("  installs:", "part of the image" if package == CHROME else adb("install", "-r", path).strip()[-60:]); say("  own managed settings:", len(keys(package))); quiet(package)
    OWN = package in (BRAVE, CHROME); pre = "" if OWN else "com.android.browser:"
    if OWN: restrict(package, {"TosDialogBehavior": 2, "IncognitoModeAvailability": 1, "BraveAIChatEnabled": False})
    sh(f"logcat -c; monkey -p {package} -c android.intent.category.LAUNCHER 1"); time.sleep(12); say("  first start:", top(), texts()[:30]); questions(); quiet(package)
    bad = [f"localhost:8800/blocked-{n}" for n in ("text", "list", "plain")]
    block(package, "none", {})
    block(package, "text", {"com.android.browser:URLBlocklist": json.dumps(bad)})
    block(package, "list", {"com.android.browser:URLBlocklist": bad})
    block(package, "plain", {"URLBlocklist": json.dumps(bad)})
    # everything blocked but one address
    sh(f"am force-stop {package}"); restrict(package, {pre + "URLBlocklist": '["*"]', pre + "URLAllowlist": '["localhost:8800/allowed-only"]'})
    say("  only one address allowed: it opens", go(package, "/allowed-only", 12), "another opens", go(package, "/other", 8)); restrict(package, {}); sh(f"am force-stop {package}")
    ads.clear(); go(package, f"/ads{int(time.time())}", 20); say("  ads as delivered:", dict(ads))
    n = len(hits); go(package, "/upload", 8); middle(); questions(); say("  file dialog:", top(), texts()[:8]); sh("input keyevent BACK"); time.sleep(1)
    before = sh("ls /sdcard/Download"); go(package, "/save", 8); middle(); say("  download asks:", texts()[:10]); questions(); time.sleep(5)
    say("  download: loaded", "/paper.pdf" in hits[n:], "files", sh("ls /sdcard/Download /sdcard/Android/data/%s/files/Download 2>/dev/null; content query --uri content://media/external/downloads --projection _display_name | tail -3; find /sdcard /data/data/%s -name '*paper*' 2>/dev/null | head" % (package, package)).split())
    ads.clear(); go(package, "/camera", 8); questions(); time.sleep(4); say("  camera and microphone:", dict(ads))
    ads.clear(); go(package, "/print", 8); middle(); time.sleep(4); say("  print from the page:", dict(ads), top(), texts()[:12]); sh("input keyevent BACK")
    go(package, "/allowed-menu", 8)
    x = sh("uiautomator dump /sdcard/u.xml; cat /sdcard/u.xml"); say("  buttons:", sorted(set(re.findall(r'resource-id="[^"]*:id/([^"]+)"', x)))[:60])
    for p in (r'content-desc="(?i:more options|menu|more)[^"]*"', r'resource-id="[^"]*(?i:more|menu|overflow)[^"]*"'):
        if tap(p): say("  menu:", texts()[:70]); sh("input keyevent BACK"); break
    cookies.clear(); sh(f"pm clear {package}"); go(package, "/allowed-cleared", 15); say("  after clearing: cookies", cookies); say("  crashes:", sh("logcat -d -b crash -v brief")[:300])
adb("wait-for-device"); adb("root"); time.sleep(3); adb("wait-for-device")
adb("install", "-r", os.environ["GUPPY_APK"])
for _ in range(20):
    o = sh(f"dpm set-device-owner {APP}/.admin.AdminReceiver")
    if "Success" in o: break
    time.sleep(3)
say("owner", o.strip()[:120]); say(sh("dumpsys webviewupdate | head -30"))
adb("reverse", "tcp:8800", "tcp:8800")
for p in WEBVIEW + [BRAVE, CHROME]:
    try: small(p)
    except Exception as e: say("trial stopped:", repr(e))
say("END")
