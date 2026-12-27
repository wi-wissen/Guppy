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
for p in (TITANIUM, BRAVE):
    if version(p) == "none": say(p, "is not installed"); continue
    k = keys(p); say(p, version(p), len(k), "settings; missing of ours:", [x for x in VALUES if x not in k])
    for v in ({}, VALUES):
        try: trial(p, v)
        except Exception as e: say("trial stopped:", repr(e))
adb("uninstall", TITANIUM); say("END")
