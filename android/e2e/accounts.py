#!/usr/bin/env python3
"""Further accounts of a pupils' tablet: added by an admin, with a password, apart from everything that belongs to "Schule".

    GUPPY_APK, GUPPY_APK_NEXT  the test build and its update
    ANDROID_HOME               the Android SDK, for a small app
    GUPPY_OUT                  directory for screenshots and logs (default: e2e-out)

For a fresh emulator with Chrome. The teacher is OpenSSH.
"""
import json
import os
import re
import tempfile
import time

from frozen import report
from tablet import APP, Picture, Teacher, adb, build_app, check, end, give_up, reconnect, reset_done, said, say, school_key, sees, set_up, shell, shot, tap, until

CHROME = "com.android.chrome"
LATER = "org.example.later"  # an app of the school that comes when the account is there already
NAME, PASSWORD = "Weber", "geheim12"  # a name the shell needs no quotes for
WHO = ("Who is signing in?", "Wer meldet sich an?")
# The last two are Android's own beginning for every further user, on phones.
ALWAYS, ANDROID = {"no_factory_reset", "no_safe_boot", "no_add_user"}, {"no_sms", "no_outgoing_calls"}
key = school_key(tempfile.mkdtemp())
with open(key, encoding="utf-8") as f:
    private = f.read()


def ask(user, command, extras=""):
    """The receiver of the test build in this account: without a user Android would ask all of them."""
    text = shell(f"am broadcast --user {user} -n {APP}/.E2eReceiver --es do {command} {extras}")
    found = re.search(r'result=1, data="(.*)"', text, re.S)
    return found.group(1) if found else ""


def facts(user, command="accounts"):
    try:
        return json.loads(ask(user, command))
    except ValueError:
        return {}


def users():
    return {int(number): rest for number, rest in re.findall(r"UserInfo\{(\d+):(.*)", shell("pm list users"))}


def current():
    """After an update Guppy starts anew and closes USB debugging for a moment: then adb answers, not the tablet."""
    said = []
    until(lambda: said.append(shell("am get-current-user").strip()) or said[-1].isdigit(), 30)
    return int(said[-1]) if said[-1].isdigit() else -1


def in_front():
    return next((line.strip() for line in shell("dumpsys activity activities").splitlines() if "ResumedActivity" in line), "")


def leave():
    """Signs out. Guppy starts there only after the password has opened the files: an order before that is lost."""
    until(lambda: facts(user).get("here"), 60)
    ask(user, "account_leave")
    return until(lambda: current() == 0, 30)


def is_locked():
    return bool(re.search(r"(mShowingLockscreen|isKeyguardShowing|mIsShowing|showing)=true", shell("dumpsys window | grep -iE 'keyguard|showing'")))


def sign_in():
    """Types the password on Android's own page. Only what has arrived completely is sent: five wrong ones make it wait."""
    seen = []
    for at in range(8):
        shell("input keyevent WAKEUP; " + ("wm dismiss-keyguard" if at % 2 else f"input swipe {WIDTH // 2} {HEIGHT * 9 // 10} {WIDTH // 2} {HEIGHT // 5} 150"))
        time.sleep(3)
        shell("input keyevent MOVE_END; input keyevent " + " ".join(["DEL"] * 12) + f"; sleep 1; input text {PASSWORD}")
        time.sleep(2)
        seen.append(max((word.count("\u2022") for word in said()), default=0))
        if seen[-1] == len(PASSWORD):
            shell("input keyevent ENTER")
            if until(lambda: not is_locked(), 15):
                print(f"note  dots seen: {seen}")
                return True
    print(f"note  dots seen: {seen}, {said()}")
    shot("accounts-not-open")
    return False


def why():
    return shell("logcat -d -v time | grep -E 'Guppy|DevicePolicyManager|UserManagerService|UserController' | grep -vE 'Timing|StorageManager' | tail -25")


def goes_on(when):
    """The Guppy of the shared account has a teacher on the line: it must not die when somebody else comes to the front."""
    global process
    now = shell(f"pidof {APP}")
    check(f"{when}: nothing has crashed", "wi_wissen" not in shell("logcat -d -b crash -v brief"), shell("logcat -d -b crash -v brief | tail -40"))
    check(f"{when}: Guppy goes on at home", process in now.split(), (process, now, shell(f"logcat -d -b events -v time | grep -E 'am_(kill|proc_died|crash|anr|low_memory)' | grep {APP} | tail -5; logcat -d -v time | grep -E '(Killing|died|Force stopping|LMK|lowmemorykiller).*({APP}|lowmem)' | tail -8")))
    if "am_anr" in shell(f"logcat -d -b events | grep {APP}"):
        trace = shell('newest=$(ls -t /data/anr/anr_* 2>/dev/null | head -1); [ -n "$newest" ] && cat "$newest"')
        print("\n".join("      @ " + line for line in report(trace, APP)), flush=True)
    process = home()


def home():
    """The process of the shared account."""
    return next((line.split()[1] for line in shell("ps -A -o USER,PID,NAME").splitlines() if line.endswith(APP) and line.startswith("u0_")), "")


def connected():
    adb("forward", "tcp:47100", "tcp:47100")
    for _ in range(8):
        found = Teacher(key, "e2e-01")
        if until(lambda: found.state, 8):
            return found
        found.close()
    return found


set_up({
    "device.json": {"room": "e2e", "number": "01"}, "admin.json": {"password": "e2e-password", "root_password": "e2e-main-password"}, "classroom.json": {"private_key": private},
    "android.json": {"apps": [{"package": LATER, "source": "fdroid"}]},
    "network.json": {"wifi": {"ssid": "AndroidWifi", "password": ""}},
}, os.environ["GUPPY_APK"])
until(reset_done, 120)
WIDTH, HEIGHT = Picture().width, Picture().height

say("Only the shared account")
check("signs in without a question", not facts(0).get("choosing") and not sees(*WHO, seconds=5), said())

say("An admin adds a user")
check("not with a password that Android does not take", ask(0, "account_add", f"--es name {NAME} --es password 12") == "PASSWORD", why())
check("and nothing half is left", until(lambda: list(users()) == [0], 30), users())
started = time.monotonic()
if ask(0, "account_add", f"--es name {NAME} --es password {PASSWORD}") != "added":
    give_up("added", why())
print(f"note  {time.monotonic() - started:.0f} s")
user = max(users())
check("the account is there", user >= 10, users())
check("nobody has come to the front for it", current() == 0)
check("its files are closed", until(lambda: "running" not in users()[user], 30), users())

say("Who signs in")
ask(0, "reset")
time.sleep(2)
until(lambda: facts(0, "state").get("resetting") is False, 120)
check("the tablet asks after signing out", sees(*WHO), said())
shot("accounts-1-who")
teacher = connected()
shell("logcat -b crash -c")
process = home()
teacher.send(cmd="pictures", on=True)
check("the teacher sees the tablet before", until(lambda: teacher.pictures > 0 and teacher.state.get("picture") == "ok", 40), teacher.state)
tap(NAME)
shot("accounts-2-touched")
check("Android opens the account", until(lambda: current() == user, 20), why())
check("and asks for its password", until(is_locked, 20))
time.sleep(3)
shot("accounts-2-password")
check("the teacher gets no picture: no session", teacher.becomes("picture", "none"), teacher.state)
if not check("the password opens it", sign_in()):
    give_up("without it nothing else can be tried", in_front())
check("Guppy is the start screen there", until(lambda: f"u{user} {APP}/.HomeActivity" in in_front(), 60), in_front())
check("and has the settings of the school", until(lambda: facts(user).get("finished"), 90), (facts(user), why()))
check("with the name of the account", until(lambda: any(NAME in words for words in said()), 20), said())
shot("accounts-3-there")

goes_on("in the account")

say("No rule for pupils there")
rules = set(facts(user).get("rules", []))
check("only what always holds", rules - ANDROID == ALWAYS, rules)
own = re.search(rf"UserInfo\{{{user}:.*?(?=UserInfo\{{|\Z)", shell("dumpsys user"), re.S)
print("note ", re.sub(r"\s+", " ", own.group(0))[:1500] if own else "nothing about the user")
by_guppy = re.search(r"Device policy.*?restrictions:(.*?)Effective", own.group(0) if own else "", re.S)
check("and Guppy has forbidden nothing else", not by_guppy or not any(rule in by_guppy.group(1) for rule in ANDROID), by_guppy and by_guppy.group(1))
check("all apps", CHROME in facts(user).get("apps", []), facts(user))
shell(f"am start --user {user} -a android.settings.SETTINGS")
check("Android's settings open", until(lambda: "settings" in in_front().lower(), 20), in_front())
time.sleep(5)
check("and stay open", "settings" in in_front().lower(), in_front())
shot("accounts-4-settings")
teacher.send(cmd="lock")
time.sleep(5)
check("the lock of a teacher does not reach it", "settings" in in_front().lower() and current() == user, in_front())
teacher.send(cmd="unlock")
check("and is lifted", teacher.becomes("locked", False))
pictures = teacher.pictures
time.sleep(5)
check("still nothing to see for the teacher", teacher.state.get("picture") == "none", (teacher.state, teacher.pictures - pictures))

say("What is in it stays")
for whose in (0, user):
    shell(f"mkdir -p /data/user/{whose}/{CHROME}/files /data/media/{whose}/Download; echo x > /data/user/{whose}/{CHROME}/files/marker; echo x > /data/media/{whose}/Download/marker")


def left(whose):
    return [shell(f"ls {path} 2>/dev/null").strip() != "" for path in (f"/data/user/{whose}/{CHROME}/files/marker", f"/data/media/{whose}/Download/marker")]


ask(0, "reset")
check("\"Schule\" is emptied", until(lambda: left(0) == [False, False] and facts(0, "state").get("resetting") is False, 180), left(0))
check("the account is not", left(user) == [True, True], left(user))
check("and stays in front", current() == user, in_front())
check("a reset there does nothing", ask(user, "reset") == "ok" and not until(lambda: left(user) != [True, True], 8), left(user))

say("An app of the school that comes later")
folder = tempfile.mkdtemp()
app = build_app(folder, LATER, """<application android:label="Later"><activity android:name="android.app.Activity" android:exported="true">
    <intent-filter><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter>
    </activity></application>""", os.path.join(os.path.dirname(os.path.abspath(__file__)), "list"))


def install(apk):
    """By the Guppy of the shared account, as it installs the apps of the school."""
    adb("push", apk, "/sdcard/Download/new.apk")
    return ask(0, "install", "--es file /sdcard/Download/new.apk")


print("note ", install(app))
check("is there for the shared account only", until(lambda: LATER in shell("pm list packages --user 0"), 30) and LATER not in shell(f"pm list packages --user {user}"))
shell("input keyevent HOME")
check("and for the account as soon as its start screen comes", until(lambda: LATER in facts(user).get("apps", []), 40), (facts(user), why()))

say("Signing out")
check("leads to the shared account", leave(), why())
check("which asks again", sees(*WHO), (said(), in_front()))
check("the files of the account are closed", until(lambda: "running" not in users()[user], 30) and left(user) == [False, False], users())
tap("School")
check("\"School\" needs no password", until(lambda: not facts(0).get("choosing"), 20) and not is_locked())
check("the rules for pupils are back", until(lambda: {"no_airplane_mode", "no_sms", "no_config_wifi"} <= set(facts(0).get("rules", [])), 20), facts(0).get("rules"))
check("and the picture for the teacher", teacher.becomes("picture", "ok", 40), teacher.state)
teacher.close()

goes_on("back again")

say("A restart")
boot = facts(0, "state")["boot"]
adb("reboot")
time.sleep(20)
reconnect(boot + 1)
until(lambda: facts(0, "state").get("resetting") is False, 180)
check("the tablet asks at the start", current() == 0 and sees(*WHO, seconds=60), said())
check("and opens the account", ask(0, "account_enter", f"--es name {NAME}") == "true" and until(is_locked, 30), why())
check("with its password", sign_in())
check("everything is still there", until(lambda: left(user) == [True, True], 30), left(user))
check("Guppy is in front", until(lambda: f"u{user} {APP}/.HomeActivity" in in_front(), 60), in_front())

say("Guppy updates itself while the account is in front")
print("note ", install(os.environ["GUPPY_APK_NEXT"]))
check("for both", until(lambda: facts(0, "state").get("version") == 2 and facts(user, "state").get("version") == 2, 120), (facts(0, "state").get("version"), facts(user, "state").get("version")))
check("the account goes on", current() == user and until(lambda: facts(user).get("here") and facts(user).get("name") == NAME, 60), facts(user))
check("home still knows that somebody else is in front", facts(0).get("away") is True, facts(0))
check("and nothing is lost", left(user) == [True, True])

say("Without the right that a cable gives")
check("the shared account comes to the front", leave(), why())
check("the accessibility service is back", until(lambda: facts(0, "state").get("accessibility"), 30))
shell(f"pm revoke --user 0 {APP} android.permission.WRITE_SECURE_SETTINGS")  # ends the app
check("it runs as a person has switched it on", until(lambda: facts(0, "state").get("accessibility") and not facts(0, "state").get("secure_settings"), 60), facts(0, "state"))
started = time.monotonic()
check("the account opens", ask(0, "account_enter", f"--es name {NAME}") == "true" and until(is_locked, 30), why())
print(f"note  {time.monotonic() - started:.0f} s")
check("with its password", sign_in())
check("the shared account comes to the front again", leave(), why())
check("and the service comes back by itself", until(lambda: facts(0, "state").get("accessibility"), 60), facts(0, "state"))

if int(os.environ["GUPPY_API"]) >= 36:  # on Android 11 its password page takes no keys then: only Guppy ends the service before
    say("An account that somebody else than Guppy has brought to the front")
    shell("logcat -c")
    shell(f"am switch-user {user}")
    check("Android asks for the password", until(lambda: current() == user and is_locked(), 30), why())
    check("which opens it", sign_in())
    check("signing out leads to the shared account all the same", leave(), why())
    print("note ", shell("logcat -d -v time | grep -E 'not signed out|logoutUser'").strip())
    check("and closes the files", until(lambda: "running" not in users()[user], 30), users())

say("Away again")
check("an admin removes the account", ask(0, "account_remove", f"--es name {NAME}") == "true", why())
check("with everything in it", until(lambda: list(users()) == [0] and shell(f"ls -d /data/user/{user} 2>/dev/null").strip() == "", 60), (users(), shell(f"ls -la /data/user/{user}")))
ask(0, "reset")
time.sleep(2)
until(lambda: facts(0, "state").get("resetting") is False, 120)
check("and nobody is asked any more", not facts(0).get("choosing"))
shell("setprop fw.max_users 1")
check("a tablet that allows none says so", ask(0, "account_add", f"--es name {NAME} --es password {PASSWORD}") == "TOO_MANY", why())
end()
