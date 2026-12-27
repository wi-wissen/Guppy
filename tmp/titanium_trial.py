"""Do central settings work in Titanium, and the same settings in Brave: developer tools, home page, bookmarks, forced extension, flags, web store."""
import pathlib
src = (pathlib.Path(__file__).parent / "browser_trial.py").read_text(); exec(src[:src.index('adb("wait-for-device"); adb("root")')])
TITANIUM = "io.github.jqssun.helium"; UBOL = "ddkjiahejlhfcafbddmgiahcphecmpfh"
VALUES = {"URLBlocklist": ["10.0.2.2:8800/blocked", "chromewebstore.google.com", "chrome://flags", "brave://flags"], "IncognitoModeAvailability": 1, "TosDialogBehavior": 2, "BrowserSignin": 0,
          "PasswordManagerEnabled": False, "DeveloperToolsAvailability": 2, "HomepageLocation": "http://10.0.2.2:8800/home", "HomepageIsNewTabPage": False,
          "ManagedBookmarks": json.dumps([{"toplevel_name": "School"}, {"name": "Timetable", "url": "http://10.0.2.2:8800/plan"}]),
          "ExtensionInstallBlocklist": ["*"], "ExtensionInstallForcelist": [f"{UBOL};https://clients2.google.com/service/update2/crx"]}
def trial(package, values):
    say(f"\n===== {package} {version(package)}", "WITH" if values else "WITHOUT", "settings")
    sh(f"am force-stop {package}; pm clear {package}"); restrict(package, values)
    for p in re.findall(r"(android\.permission\.\S+): granted=false", sh(f"dumpsys package {package}")): sh(f"pm grant {package} {p}")
    sh(f"logcat -c; monkey -p {package} -c android.intent.category.LAUNCHER 1"); time.sleep(60)
    say("  first start:", top()); say("  shows:", texts()[:30])
    if not go(package, "/allowed-first", 25):
        say("  the link waits behind the questions"); sh(f"am set-debug-app --persistent {package}; echo '_ --disable-fre --no-first-run --no-default-browser-check' > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line; am force-stop {package}"); say("  without the questions:", go(package, "/allowed-second", 40))
    say("  allowed page:", go(package, "/allowed-x", 15), "| blocked page reached the server:", go(package, "/blocked", 15)); say("  shows:", texts()[:14])
    time.sleep(40 if values else 0); ad_test(package); say("  menu:", menu(package))
    go(package, "/allowed-for-tools", 15); page = Page(package); pol = page.text("chrome://policy", 12); say("  policy page:", pol[:120])
    for k in values: at = pol.find(k + " "); say("    ", k, "->", pol[at:at + 260] if at >= 0 else "not listed")
    for u in ("chrome://flags", "chrome://extensions", "https://chromewebstore.google.com", "chrome://settings"): say("  ", u, "->", page.text(u, 12)[:400])
    n = len(hits); tap(r'(?:content-desc="(?i:open the home page|home)"|id/home_button")'); time.sleep(8); say("  home button leads to", hits[n:][-3:])
    if values:
        restrict(package, {**values, "URLBlocklist": ["*"], "URLAllowlist": ["10.0.2.2:8800/allowed-only"]}); time.sleep(8)
        say("  changed while it runs, all blocked but one address: it opens", go(package, "/allowed-only", 15), "| another reaches the server", go(package, "/other", 12))
    cookies.clear(); sh("input keyevent HOME"); say("  clear:", sh(f"pm clear {package}").strip()); restrict(package, {**values, "URLBlocklist": []}); go(package, "/allowed-after-clear", 40); say("  after clearing: cookie", cookies)
    crash = sh("logcat -d -b crash -v brief"); say("  crashes:", len(re.findall("FATAL EXCEPTION|Fatal signal", crash)), crash[:1200])
adb("wait-for-device"); adb("root"); time.sleep(3); adb("wait-for-device"); say("processors:", sh("getprop ro.product.cpu.abilist").strip())
adb("install", "-r", os.environ["GUPPY_APK"])
for _ in range(20):
    if "Success" in sh(f"dpm set-device-owner {APP}/.admin.AdminReceiver"): break
    time.sleep(3)
say("install Titanium", adb("install", "-r", os.environ["TITANIUM_APK"], t=900).strip()[-300:]); say("install Brave", adb("install", "-r", os.environ["BRAVE_APK"], t=900).strip()[-80:])
adb("uninstall", TITANIUM)
# Brave alone: its pages about settings, then the file dialog and a download
trial(BRAVE, VALUES)
restrict(BRAVE, {**VALUES, "PromptForDownloadLocation": False}); adb("reverse", "tcp:8801", "tcp:8801")
class Files(http.server.BaseHTTPRequestHandler):
    def log_message(self, *_): pass
    def do_GET(self):
        hits.append(self.path); page = {"/upload": "<title>up</title><style>input{position:fixed;inset:0;width:100%;height:100%;background:#fc0}</style><input type=file onchange=\"fetch('/got-'+this.files.length)\">",
            "/save": "<title>save</title><style>a{position:fixed;inset:0;background:#0cf}</style><a href=/paper.pdf download>SAVE</a>"}.get(self.path)
        self.send_response(200); self.send_header("Content-Type", "text/html" if page else "application/pdf"); self.end_headers(); self.wfile.write((page or "%PDF-1.4 x").encode())
threading.Thread(target=http.server.ThreadingHTTPServer(("0.0.0.0", 8801), Files).serve_forever, daemon=True).start()
def open_(path): sh(f"am start -a android.intent.action.VIEW -d 'http://localhost:8801{path}' {BRAVE}"); time.sleep(15)
def tap_page(y): w, h = map(int, re.findall(r"(\d+)x(\d+)", sh("dumpsys window displays | grep -oE 'cur=[0-9]+x[0-9]+'"))[0]); say("   tap on", w, h); sh(f"input tap {w // 2} {h * y // 10}"); time.sleep(8)
open_("/upload")
for y in (5, 6, 1, 2):
    tap_page(y); say("  file dialog:", top(), texts()[:10])
    if BRAVE not in top(): break
sh("input keyevent BACK"); time.sleep(2); open_("/save"); tap_page(5); say("  download:", "/paper.pdf" in hits, texts()[:8], sh("ls -l /sdcard/Download"))
sh(f"am force-stop {BRAVE}")
# Titanium under translation: does it draw a page without its sandbox? Only to see its settings at work.
adb("install", "-r", os.environ["TITANIUM_APK"], t=900)
for flags in ("--single-process", "--no-sandbox"):
    say("\nTitanium with", flags); sh(f"pm clear {TITANIUM}"); restrict(TITANIUM, VALUES)
    sh(f"am set-debug-app --persistent {TITANIUM}; echo '_ {flags} --disable-fre --no-first-run' > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line")
    if not go(TITANIUM, "/allowed-first", 60): say("  no page:", texts()[:8]); continue
    say("  allowed page:", go(TITANIUM, "/allowed-x", 30), "| blocked page reached the server:", go(TITANIUM, "/blocked", 30), texts()[:12])
    time.sleep(60); ad_test(TITANIUM); page = Page(TITANIUM); pol = page.text("chrome://policy", 30)
    for k in VALUES: at = pol.find(k + " "); say("    ", k, "->", pol[at:at + 260] if at >= 0 else "not listed")
    for u in ("chrome://extensions", "chrome://flags", "https://chromewebstore.google.com"): say("  ", u, "->", page.text(u, 30)[:400])
    break
say("END")
