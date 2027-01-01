/* Examples for the pages about the files. The messages under "Common mistakes" are the real ones: the page runs the check. */
import type { ConfigFileName } from "../config/checks";
import type { Topic } from "../config/topics";

interface Example {
  smallest: string;
  full?: string;
  /** Each has at least one problem. */
  mistakes: string[];
}

export const EXAMPLES: Partial<Record<ConfigFileName, Example>> = {
  "device.json": {
    smallest: '{\n  "version": 1,\n  "room": "r204",\n  "number": "07"\n}',
    full: '{\n  "version": 1,\n  "room": "r204",\n  "number": "00",\n  "role": "teacher",\n  "login": "screen"\n}',
    mistakes: ['{\n  "version": 1,\n  "room": "R 204",\n  "number": "07"\n}'],
  },
  "admin.json": {
    smallest: '{\n  "version": 1,\n  "password": "a long password",\n  "root_password": "another one, for the safe"\n}',
    mistakes: [
      '{\n  "version": 1,\n  "password": "too short",\n  "root_password": "another one, for the safe"\n}',
      '{\n  "version": 1,\n  "password": "a long password",\n  "root_password": "a long password"\n}',
    ],
  },
  "network.json": {
    smallest: '{\n  "version": 1,\n  "wifi": { "ssid": "School", "password": "the Wi-Fi password" }\n}',
    full: '{\n  "version": 1,\n  "wifi": {\n    "ssid": "School",\n    "password": "the Wi-Fi password",\n    "hidden": true\n  }\n}',
    mistakes: ['{\n  "version": 1,\n  "wifi": { "ssid": "School", "password": "short" }\n}'],
  },
  "android.json": {
    smallest: '{\n  "version": 1,\n  "remove": ["music"]\n}',
    full: `{
  "version": 1,
  "add": [
    { "package": "org.krita", "source": "fdroid" },
    {
      "package": "org.example.app",
      "source": "https://downloads.example.org/app.apk",
      "signer": "9c2db70513515fdbfbbc585b3edf3d7123d4dc67c94ffd306361c1d79bbf18ac",
      "notifications": true
    }
  ],
  "remove": ["music", "calendar"],
  "kiosk": { "enabled": false, "packages": ["org.krita"] },
  "home": { "dock": ["com.brave.browser"], "pages": [["org.krita"]] },
  "app_sets": [{ "name": "Test", "items": ["org.krita"] }]
}`,
    mistakes: [
      '{\n  "version": 1,\n  "add": [{ "package": "Krita", "source": "fdroid" }]\n}',
      '{\n  "version": 1,\n  "add": [{ "package": "org.example.app", "source": "https://example.org/app.apk" }]\n}',
      '{\n  "version": 1,\n  "apps": [],\n  "remove": ["music"]\n}',
    ],
  },
  "desktop.json": {
    smallest: '{\n  "version": 1,\n  "bookmarks": [{ "title": "Moodle", "url": "https://moodle.example.org" }]\n}',
    full: `{
  "version": 1,
  "bookmarks": [
    { "title": "Moodle", "url": "https://moodle.example.org" },
    { "title": "Timetable", "url": "https://example.org/plan" }
  ],
  "wallpaper": "school.jpg",
  "appearance": { "style": "light", "accent": "green" }
}`,
    mistakes: [
      '{\n  "version": 1,\n  "bookmarks": [{ "title": "Moodle", "url": "moodle.example.org" }]\n}',
      '{\n  "version": 1,\n  "appearance": { "accent": "gold" }\n}',
    ],
  },
  "netdrives.json": {
    smallest: '{\n  "version": 1,\n  "services": [\n    {\n      "name": "School cloud",\n      "drives": [{ "name": "My files", "url": "davs://cloud.example.org/remote.php/dav/files/{user}" }]\n    }\n  ]\n}',
    full: `{
  "version": 1,
  "services": [
    {
      "name": "School",
      "domain": "school.example",
      "drives": [
        { "name": "My files", "url": "smb://server/home/{user}", "personal": true },
        { "name": "Class", "url": "smb://server/class" }
      ]
    }
  ]
}`,
    mistakes: ['{\n  "version": 1,\n  "services": [\n    { "name": "School", "drives": [{ "name": "Class", "url": "\\\\\\\\server\\\\class" }] }\n  ]\n}'],
  },
  "classroom.json": {
    smallest: '{\n  "version": 1,\n  "private_key": "-----BEGIN OPENSSH PRIVATE KEY-----\\n…\\n-----END OPENSSH PRIVATE KEY-----\\n"\n}',
    mistakes: ['{\n  "version": 1,\n  "private_key": "generate-me"\n}', '{\n  "version": 1,\n  "private_key": "OurSchool2026"\n}'],
  },
  "server.json": {
    smallest: '{\n  "version": 1,\n  "key": "…"\n}',
    full: '{\n  "version": 1,\n  "key": "…",\n  "server": "r12-01"\n}',
    mistakes: ['{\n  "version": 1,\n  "key": "OurSchool2026"\n}'],
  },
};
/** The secrets in these are left out on purpose, so they do not pass the check. */
export const WITHOUT_SECRET: readonly ConfigFileName[] = ["classroom.json", "server.json"];

/** What the forms of the documentation show at first: filled in, never empty. The page cannot save it. */
export function editorExample(topic: Topic, language: "de" | "en"): string {
  const de = language === "de";
  const examples: Partial<Record<Topic, object>> = {
    apps: { add: [{ package: "org.krita", source: "fdroid" }], remove: ["music"] },
    desktop: {
      bookmarks: [
        { title: "Moodle", url: "https://moodle.example.org" }, { title: "Wikipedia", url: `https://${language}.wikipedia.org` },
        { title: de ? "Schulwebsite" : "School website", url: "https://www.schule.example" },
      ],
      appearance: { style: "light", accent: "green" },
    },
    netdrives: { services: [{ name: de ? "Schulserver" : "School server", drives: [
      { name: de ? "Mein Laufwerk" : "My drive", url: "smb://server/home/{user}", personal: true }, { name: de ? "Klasse 7b" : "Class 7b", url: "smb://server/7b" },
    ] }] },
    classroom: { private_key: "example" },
    server: { key: "example", server: "r12-01" },
  };
  return JSON.stringify({ version: 1, ...examples[topic] });
}
