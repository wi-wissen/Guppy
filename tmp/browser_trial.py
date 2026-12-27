"""Do central settings work in Brave (and in the Chrome of the image)? A device owner sets them, the page and the menu tell."""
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
AD = {"doubleclick": "https://securepubads.g.doubleclick.net/tag/js/gpt.js", "criteo": "https://static.criteo.net/js/ld/ld.js", "outbrain": "https://widgets.outbrain.com/outbrain.js",
      "taboola": "https://cdn.taboola.com/libtrc/unip/1/tfa.js", "twitter": "https://static.ads-twitter.com/uwt.js", "control": "https://ajax.googleapis.com/ajax/libs/jquery/3.7.1/jquery.min.js"}
class Site(http.server.BaseHTTPRequestHandler):
    def log_message(self, *_): pass
    def do_GET(self):
        hits.append(self.path)
        if self.path.startswith("/report?"):
            k, v = self.path[8:].split("="); ads[k] = v
        if self.path.startswith("/allowed"): cookies.append(self.headers.get("Cookie"))
        body = f"<title>page {self.path}</title><h1>Hello</h1>"
        if self.path.startswith("/ads"):
            body += "".join(f'<script src="{u}" onload="fetch(\'/report?{k}=loaded\')" onerror="fetch(\'/report?{k}=blocked\')"></script>' for k, u in AD.items())
            # a blocker may answer with an empty stand-in; the real one knows its version
            body += "<script>setTimeout(()=>{let v='none';try{v=''+googletag.getVersion()}catch(e){}fetch('/report?gptversion='+(v||'empty'))},6000)</script>"
        self.send_response(200); self.send_header("Content-Type", "text/html"); self.send_header("Set-Cookie", "pupil=mia; Max-Age=99999"); self.end_headers(); self.wfile.write(body.encode())
threading.Thread(target=http.server.ThreadingHTTPServer(("0.0.0.0", 8800), Site).serve_forever, daemon=True).start()
HOST = "http://10.0.2.2:8800"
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
            pages = [t for t in json.load(urllib.request.urlopen(f"{self.base}/json/list", timeout=20)) if t.get("type") == "page"]
            ws = websocket.create_connection(pages[0]["webSocketDebuggerUrl"], timeout=25, suppress_origin=True); n = [0]
            def call(method, **params):
                n[0] += 1; ws.send(json.dumps({"id": n[0], "method": method, "params": params}))
                while True:
                    m = json.loads(ws.recv())
                    if m.get("id") == n[0]: return m
            call("Page.enable"); nav = call("Page.navigate", url=url); time.sleep(wait)
            js = "(()=>{const w=n=>{let s='';if(n.nodeType==3)s+=n.textContent;if(n.shadowRoot)n.shadowRoot.childNodes.forEach(c=>s+=w(c));if(!['STYLE','SCRIPT'].includes(n.nodeName))n.childNodes.forEach(c=>s+=w(c));return s+' '};return document.title+' | '+location.href+' | '+w(document.documentElement)})()"
            m = call("Runtime.evaluate", expression=js, returnByValue=True); ws.close()
            return re.sub(r"\s+", " ", str(m.get("result", {}).get("result", {}).get("value"))) + ((" / navigate: " + nav["result"]["errorText"]) if nav.get("result", {}).get("errorText") else "")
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
SCHOOL = {"URLBlocklist": ["10.0.2.2:8800/blocked", "example.org"], "IncognitoModeAvailability": 1, "TosDialogBehavior": 2, "BrowserSignin": 0,
          "PasswordManagerEnabled": False, "SearchSuggestEnabled": False, "MetricsReportingEnabled": False, "PromotionsEnabled": False, "PromotionalTabsEnabled": False,
          "GenAiDefaultSettings": 2, "GeminiSettings": 1, "AIModeSettings": 1, "SearchContentSharingSettings": 1, "GenAILocalFoundationalModelSettings": 1, "BuiltInAIAPIsEnabled": False}
ONLY_BRAVE = {"BraveAIChatEnabled": False, "BraveWalletDisabled": True, "BraveRewardsDisabled": True, "BraveNewsDisabled": True, "BraveTalkDisabled": True, "BraveVPNDisabled": True,
              "BraveP3AEnabled": False, "BraveStatsPingEnabled": False, "BraveWebDiscoveryEnabled": False, "DefaultBraveAdblockSetting": 2}
def ad_test(package):
    for turn in range(4):
        ads.clear(); go(package, f"/ads{turn}{int(time.time())}", 15)
        if "blocked" in ads.values(): break
        time.sleep(20)
    say("  ads", dict(ads), "after tries", turn + 1)
def look(package, title, values):
    say(f"\n===== {title}: {package} {version(package)}")
    sh(f"am force-stop {package}; pm clear {package}"); restrict(package, values)
    sh(f"logcat -c; monkey -p {package} -c android.intent.category.LAUNCHER 1"); time.sleep(30)
    say("  first start:", top()); say("  shows:", texts()[:45])
    ok = go(package, "/allowed-first", 12); say("  a link right after it opens:", ok, top())
    if not ok:
        # past the questions, only to be able to look at the rest
        sh(f"am set-debug-app --persistent {package}; echo '_ --disable-fre --no-first-run --no-default-browser-check' > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line; am force-stop {package}")
        say("  without the questions:", go(package, "/allowed-second", 25), top(), texts()[:25])
    say("  allowed page:", go(package, "/allowed-x")); say("  blocked page reached the server:", go(package, "/blocked")); say("  shows:", texts()[:14])
    ad_test(package)
    say("  menu:", menu(package))
    go(package, "/allowed-for-tools"); page = Page(package)
    pol = page.text("chrome://policy", 8); say("  policy page:", pol[:200])
    for k in values:
        at = pol.find(k + " "); say("    ", k, "->", pol[at:at + 130] if at >= 0 else "not listed")
    for u in (["brave://wallet", "brave://rewards", "brave://leo-ai", "brave://settings"] if package == BRAVE else ["chrome://settings"]): say("  ", u, "->", page.text(u)[:230])
    sh(f"am start -n {package}/com.google.android.apps.chrome.Main -d chrome-native://newtab/"); time.sleep(6); say("  new tab:", texts()[:45])
    sh("input keyevent HOME"); say("  clear:", sh(f"pm clear {package}").strip()); cookies.clear()
    go(package, "/allowed-after-clear", 25); say("  after clearing: cookie", cookies, "top", top(), texts()[:12])
    if values:
        restrict(package, {**values, "URLBlocklist": ["*"], "URLAllowlist": ["10.0.2.2:8800/allowed-only"]}); time.sleep(8)
        say("  everything blocked but one address: it opens", go(package, "/allowed-only", 15), "another reaches the server", go(package, "/other", 10))
    crash = sh("logcat -d -b crash -v brief"); say("  crashes:", len(re.findall("FATAL EXCEPTION", crash)), crash[:300])
adb("wait-for-device"); adb("root"); time.sleep(3); adb("wait-for-device")
say("install Guppy", adb("install", "-r", os.environ["GUPPY_APK"]).strip()[-40:])
for _ in range(20):
    o = sh(f"dpm set-device-owner {APP}/.admin.AdminReceiver")
    if "Success" in o: break
    time.sleep(3)
say("owner", o.strip()[:120])
t = time.time(); say("install Brave", adb("install", "-r", os.environ["BRAVE_APK"], t=900).strip()[-80:], round(time.time() - t), "s")
for p in (BRAVE, CHROME):
    k = keys(p); say(p, version(p), len(k), "settings; missing of ours:", [x for x in {**SCHOOL, **(ONLY_BRAVE if p == BRAVE else {})} if x not in k])
    say("   AI:", [x for x in k if re.search(r"AI|Gemini|GenAi|Lens|Search(Content|Suggest)|Tos|Finds", x)])
for title, values in (("WITHOUT settings", {}), ("WITH settings", {**SCHOOL, **ONLY_BRAVE})):
    try: look(BRAVE, title, values)
    except Exception as e: say("trial stopped:", repr(e))
for title, values in (("WITHOUT settings", {}), ("WITH settings", SCHOOL)):
    try: look(CHROME, title, values)
    except Exception as e: say("trial stopped:", repr(e))
say("END")
