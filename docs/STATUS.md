# Status

Nothing has been tested on a real tablet yet.

## Decisions of the maintainer

- 2026-12-27: Vue components use the Options API.
- 2026-12-27: No stop before stage 1. This replaces the stage gate in the specification ("Erst danach
  beginnt die nächste"): all stages are built and tested digitally, the real tablet comes at the end.
- 2026-12-27: The coordinating session merges reviewed pull requests into `main` of this repository on its own. The pull request in `goldfish-os` stays a draft; only the maintainer merges it.
- 2026-12-27: Android 11 stays the oldest supported version. Android 12 would remove only four of ten version checks.
- The permanent signing key is created by the maintainer, never by an agent.

## How the stages are tested without a tablet

| Stage | Digital test |
| --- | --- |
| 0, 1 | Unit and screenshot tests; Android emulator in CI as real device owner, including reboots; installer against a simulated tablet |
| 2, 3, 4 | The protocol as a pure JVM module, tested against the Python code of `goldfish-os`; emulator in CI |
| 5 | Local SMB and WebDAV servers |
| 6 | The server code of `goldfish-os`; the desktop mode on an emulator |
| 7 | Load test with simulated devices |

Only a real tablet can show: factory reset protection in the recovery menu, WebUSB with real
hardware, behaviour of the manufacturer's Android, Samsung DeX, a week of lessons.

## Stages

Requirement by requirement: [SPEC-CHECK.md](SPEC-CHECK.md).

| Stage | State |
| --- | --- |
| 0, 1 | built and digitally tested: 78 of 78 emulator checks on API 30 and 36, the web installer's code sets up the real, shrunk app. Once (9d356e1, API 36) a reset left files behind; the cause is unknown. Since then the reset checks and repeats for about 40 s, and the tablet stays closed if anything is left; 12 of 12 runs clean, five runs per version every night. Known: on Android 12 and later the school Wi-Fi can be missing after the setup until the next restart, the correction is in #21. Open: real tablet; permanent signing key |
| 2, 3, 4 | on `main`, **not finished**: when a teacher starts to watch or to show a screen, the start screen comes to the front and the person is thrown out of the app in use (seen on API 30 and 36). On API 36 the app also runs out of memory and dies about 10 s after pictures begin by the way without recording (every monitor, every tablet without the right to record). Both corrections are in #21, not proven yet. The teacher tablet is not fully tested on Android either. Tablets are found on the network without being told an address, also after the network was gone (16 of 16 checks, four runs each on API 30 and 36, against Avahi). The pupil tablet passes 135 of 135 emulator checks on API 30 and 36, six runs each; the internet block measured over 400 rounds and 48 crashes of the app. If the block's own process dies, the internet is open for up to 5 s and the teacher sees it. Open: the classroom page of the teacher tablet on Android, the effect of web filter, LocalSend and USB blocks, real tablet, a room full of tablets |
| 5 | built and digitally tested: 182 of 182 emulator checks on API 30 and 36, six runs each; 224 restarts on API 36 without Android's lock screen. Open: real tablet, Windows server, Nextcloud, LernSax, saving from office apps |
| 6, 7 | the app side is in #21: desktop mode, notes and lock page on a monitor (simulated, API 36; Android 11 hides that monitor from accessibility services), school server, QR setup. Open: real tablet, real monitor, Samsung DeX, Android's own QR assistant, updates in the school network |

Known problems:

- "Show screen" on API 30: in runs of `teacher.py` the start screen came to the front when the recording started, and the
  class kept seeing it. Likely cause: the invisible page that asks for the recording shared a task with the start screen.
  It has its own in #21; `classroom.py` checks that an open app stays in front.
