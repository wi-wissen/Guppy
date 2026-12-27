"""Where Brave for Android comes from, who signs it and which settings it takes. Reads only."""
import hashlib, io, json, os, pathlib, re, subprocess, urllib.error, urllib.request, zipfile
SDK = pathlib.Path(os.environ["ANDROID_HOME"])
new = lambda p: max(SDK.glob(p), key=lambda q: [int(x) for x in re.findall(r"\d+", str(q.relative_to(SDK)))])
SIGNER, AAPT = new("build-tools/*/apksigner"), new("build-tools/*/aapt2")
def get(url, method="GET", **h):
    r = urllib.request.Request(url, method=method, headers={"User-Agent": "Guppy", **h})
    return urllib.request.urlopen(r, timeout=120)
def head(url):
    try:
        with get(url, "HEAD") as r: print("HEAD", r.status, url, "->", r.url.split("?")[0], r.headers.get("Content-Length"), r.headers.get("ETag"))
        return True
    except urllib.error.HTTPError as e: print("HEAD", e.code, url)
    except OSError as e: print("HEAD", e, url)
print("== GitHub releases with APKs")
auth = {"Authorization": "Bearer " + os.environ["GH_TOKEN"]}
found = {}
for page in (1, 2, 3):
    for rel in json.load(get(f"https://api.github.com/repos/brave/brave-browser/releases?per_page=100&page={page}", **auth)):
        apks = [a for a in rel["assets"] if a["name"].endswith(".apk")]
        if apks and not rel["prerelease"] and len(found) < 4:
            found[rel["tag_name"]] = apks
            print(rel["tag_name"], rel["name"], rel["published_at"], "assets", len(rel["assets"]))
            for a in apks: print("   ", a["name"], a["size"])
latest = json.load(get("https://api.github.com/repos/brave/brave-browser/releases/latest", **auth))
print("latest is", latest["tag_name"], latest["name"], "apks:", [a["name"] for a in latest["assets"] if a["name"].endswith(".apk")])
names = sorted({a["name"] for v in found.values() for a in v})
for n in names: head("https://github.com/brave/brave-browser/releases/latest/download/" + n)
print("== Brave's own F-Droid repository")
base = "https://brave-browser-apk-release.s3.brave.com/fdroid/repo"
for f in ("entry.json", "index-v2.json", "index-v1.jar"): head(f"{base}/{f}")
try:
    idx = json.load(get(base + "/index-v2.json"))
    for name, p in idx["packages"].items():
        print(name, len(p["versions"]), "versions")
        for v in list(p["versions"].values())[:6]:
            m = v["manifest"]; print("   ", m["versionName"], m["versionCode"], m.get("nativecode"), v["file"]["name"], v["file"]["size"], m.get("signer"))
except Exception as e: print("index:", repr(e))
def look(name, data):
    p = pathlib.Path("/tmp") / name; p.write_bytes(data)
    print("==", name, len(data), "bytes sha256", hashlib.sha256(data).hexdigest())
    print(subprocess.run([SIGNER, "verify", "--print-certs", p], capture_output=True, text=True).stdout)
    b = subprocess.run([AAPT, "dump", "badging", p], capture_output=True, text=True).stdout
    print("\n".join(l for l in b.splitlines() if re.match(r"package|sdkV|minSdk|targetSdk|native|application-label:", l)))
    m = subprocess.run([AAPT, "dump", "xmltree", "--file", "AndroidManifest.xml", p], capture_output=True, text=True).stdout
    ref = re.search(r'APP_RESTRICTIONS"[^\n]*\n(?:[^\n]*\n)?[^\n]*resource\([^)]*\)=@(0x[0-9a-f]+)', m)
    print("restrictions resource", ref and ref[1])
    res = subprocess.run([AAPT, "dump", "resources", p], capture_output=True, text=True).stdout
    path = ref and re.search(re.escape(ref[1]) + r"[^\n]*\n\s*\([^)]*\) \(file\) (\S+)", res)
    print("file", path and path[1])
    if path:
        x = subprocess.run([AAPT, "dump", "xmltree", "--file", path[1], p], capture_output=True, text=True).stdout
        keys = re.findall(r'key\([^)]*\)="([^"]+)"', x)
        print(len(keys), "keys")
        print("  all:", " ".join(sorted(keys)))
if found:
    tag, apks = next(iter(found.items()))
    for a in apks:
        if re.search(r"arm64|x64", a["name"]): look(a["name"], get(a["browser_download_url"]).read())
