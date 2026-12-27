import { expect, it } from "vitest";
import { checkFile } from "../src/config/package";
import { androidFile, hostOf, sitesOf } from "../src/installer/websites";

const bytes = (data: unknown) => new TextEncoder().encode(JSON.stringify(data));
const written = (file: Uint8Array) => JSON.parse(new TextDecoder().decode(file));
const desktop = bytes({ version: 1, bookmarks: [{ title: "School", url: "https://school.example" }, { title: "ANTON", url: "https://anton.app/" }] });

it("needs nothing for a bookmark that opens in a window", () => {
  const { sites, kiosk } = sitesOf(desktop, null);
  expect(sites.map((it) => it.name)).toEqual(["School", "ANTON"]);
  expect(written(androidFile(sites, kiosk, desktop, null))).toEqual({ version: 1 });
});

it("keeps everything else in android.json, and reads what it wrote", () => {
  const android = bytes({ version: 1, apps: [{ package: "org.example.a", source: "fdroid" }], kiosk: { enabled: false, packages: ["org.example.a"] } });
  const { sites } = sitesOf(desktop, android);
  sites[0]!.hosts = "https://Login.example.org/path, *.video.example.org  bücher.example";
  sites[1]!.open = "browser";
  sites[1]!.kiosk = true; // there it opens in a window all the same
  sites.push({ url: "https://extra.example/", name: "Extra", bookmark: false, open: "", hosts: "", kiosk: true });
  const file = androidFile(sites, true, desktop, android);
  expect(checkFile("android.json", file)).toEqual([]);
  expect(written(file)).toEqual({
    version: 1,
    apps: [{ package: "org.example.a", source: "fdroid" }],
    web_apps: [
      { url: "https://school.example", hosts: ["login.example.org", "video.example.org", "xn--bcher-kva.example"] },
      { url: "https://anton.app/", open: "browser" },
      { url: "https://extra.example/", name: "Extra" },
    ],
    kiosk: { enabled: true, packages: ["org.example.a"], web_apps: ["https://anton.app/", "https://extra.example/"] },
  });
  const again = sitesOf(desktop, file);
  expect(written(androidFile(again.sites, again.kiosk, desktop, file))).toEqual(written(file));
});

it("leaves what is no website to the check", () => {
  expect(["a b", "https://", "x"].map(hostOf)).toEqual(["a b", "https://", "x"]);
});
