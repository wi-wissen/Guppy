#!/usr/bin/env python3
"""A pupil tablet that is only laid aside is empty the next day.

    new_day.py <package of an app that is emptied>      (called by run.sh; moves the clock of the emulator and back)
"""
import sys
import time

from tablet import APP, Picture, check, end, hook, on_top, reset_done, say, shell, shot, state, until

victim = sys.argv[1]
TRACE = f"/data/data/{victim}/files/day-marker"
DAY = 86_400


def now():
    return int(shell("date +%s"))


def set_clock(epoch):
    """By way of Android, so that the clock below it, from which the tablet wakes, is moved as well."""
    shell(f"cmd alarm set-time {epoch}000")
    if abs(now() - epoch) > 10:
        shell(f"date $(date -d @{epoch} +%m%d%H%M%Y.%S)")
    if abs(now() - epoch) > 10:
        check("the clock can be moved", False, shell("date"))


def midnight():
    """Seconds since 1970 of the next one on the tablet."""
    hours, minutes, seconds = map(int, shell("date +%H:%M:%S").split(":"))
    return now() + DAY - hours * 3600 - minutes * 60 - seconds


def is_on():
    return "mWakefulness=Awake" in shell("dumpsys power | grep mWakefulness=")


def screen(on):
    shell(f"input keyevent {'WAKEUP' if on else 'SLEEP'}")
    if not until(lambda: is_on() == on, 10):
        check(f"the screen goes {'on' if on else 'off'}", False)


def use():
    """Somebody works with an app."""
    shell(f"mkdir -p /data/data/{victim}/files; echo secret > {TRACE}")
    shell(f"monkey -p {victim} -c android.intent.category.LAUNCHER 1")
    check("an app is in use", until(lambda: on_top(victim), 20))
    time.sleep(2)


def is_left():
    return "yes" in shell(f"test -e {TRACE} && echo yes")


def emptied(seconds):
    return until(lambda: not is_left() and reset_done(), seconds)


def last():
    return state().get("reset_time")


def untouched(before):
    """Nothing was emptied, and the app is still in front. Otherwise it says which of the two it was."""
    front = [line.strip() for line in shell("dumpsys activity activities").splitlines() if "ResumedActivity" in line][:1]
    found = {"left": is_left(), "no reset": last() == before, "in front": on_top(victim)}
    if all(found.values()):
        return True, ""
    print(shell("logcat -b events -d -v time | grep -E 'wm_(create|finish|new_intent|set_resumed|task_to_front|task_removed)|screen_toggled|power_|am_(proc_died|kill|crash|anr)|user_activity|wm_pause' | tail -150"))
    print(shell("logcat -d -v time | grep -E 'Guppy|PowerManagerService|AlarmManager|TimeDetector|DreamManager|ActivityManager.*(died|clear data|ANR)|PackageManager.*(chrome|nstall)' | tail -150"))
    print(shell("settings get system screen_off_timeout; dumpsys power | grep -iE 'wakefulness|last(Sleep|Wake)|timeout|reason' | head -30; cat /proc/loadavg; date"), state(), flush=True)
    opened = shell("logcat -b events -d -v time | grep -E 'wm_(create|finish|new_intent|set_resumed|task_to_front)' | tail -20")
    return False, "\n      ".join([str(found), *front, *opened.splitlines()])


begun = time.monotonic(), now()
shell("settings put global auto_time 0")
screen(True)
hook("reset")
until(reset_done, 120)

say("The same day")
use()
before = last()
screen(False)
time.sleep(8)
check("the screen goes off and nothing is lost", is_left() and last() == before)
screen(True)
time.sleep(5)
check("nor when it goes on again", *untouched(before))

say("Midnight under somebody's hands")
set_clock(midnight() - 5)
time.sleep(25)
check("the day has changed", int(shell("date +%H")) == 0, shell("date"))
check("nobody loses the tablet they hold", *untouched(before))
screen(False)
check("it is emptied when the screen goes off", emptied(120), state())
check("and the screen stays off", not is_on())

say("An empty tablet, the days after")
before = last()
set_clock(now() + 2 * DAY)
time.sleep(10)
screen(True)
time.sleep(5)
check("is not emptied again", last() == before and not state().get("resetting"))
check("somebody finds the sign-in", until(lambda: on_top("FilesActivity"), 30))

say("Laid aside, in the cupboard at midnight")
time.sleep(4)
shell("input keyevent HOME")
use()
before = last()
# The app counts the time that has really passed, so the tablet has to live through midnight: a clock that only jumps was wrong.
evening = midnight() - 30
set_clock(evening)
screen(False)
time.sleep(8)
check("the evening before it is still there", is_left() and last() == before)
check("the alarm is an exact one", "window=0" in shell(f"dumpsys alarm | grep -A3 'NewDayReceiver'"), shell(f"dumpsys alarm | grep -B2 -A6 'NewDayReceiver' | head -40"))
check("emptied while it lies there", emptied(60), (shell("date"), shell(f"dumpsys alarm | grep -A4 {APP} | head -20"), state()))
check("without the screen", not is_on())
screen(True)

say("Taken before that")
time.sleep(8)
shell("input keyevent HOME")
use()
app = Picture()
shot("11-day-before")
screen(False)
time.sleep(2)
hook("day_before")  # as if Android had not woken the tablet at midnight
check("nothing has happened yet", is_left() and not is_on())
shell("input keyevent WAKEUP")
seen = []
for at in range(4):
    seen.append(Picture())
    shot(f"11-taken-{at}")
spots = [(x / 8, y / 8) for x in range(1, 8) for y in range(1, 8)]


def is_app(picture):
    same = sum(picture.at(x * picture.width, y * picture.height) == app.at(x * app.width, y * app.height) for x, y in spots)
    return same > len(spots) * 0.8


print(f"note  the app of the day before is on the first picture after the screen went on: {is_app(seen[0])}")
check("the cover comes at once", not any(map(is_app, seen[1:])), [is_app(p) for p in seen])
check("then it is emptied", emptied(120), state())
check("and the new session begins", until(lambda: on_top("FilesActivity"), 30))

set_clock(begun[1] + int(time.monotonic() - begun[0]))
shell("settings put global auto_time 1")
time.sleep(5)
check("the clock put right is no new day", reset_done() and is_on())
end()
