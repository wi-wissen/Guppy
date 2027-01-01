<script lang="ts">
import { defineComponent, markRaw } from "vue";
import AppIcon from "../components/AppIcon.vue";
import ConceptNote from "../components/ConceptNote.vue";
import AdviceBox from "../components/install/AdviceBox.vue";
import DeviceCard from "../components/install/DeviceCard.vue";
import FilesCard, { type LoadedRow } from "../components/install/FilesCard.vue";
import InventoryCard from "../components/install/InventoryCard.vue";
import RightsPanel from "../components/install/RightsPanel.vue";
import QrPanel from "../components/install/QrPanel.vue";
import StationPanel from "../components/install/StationPanel.vue";
import WayChoice from "../components/install/WayChoice.vue";
import StepList, { type StepRows } from "../components/install/StepList.vue";
import BasicsForm, { type Password } from "../components/setup/BasicsForm.vue";
import TickBox from "../components/setup/TickBox.vue";
import TopicList from "../components/setup/TopicList.vue";
import SiteFooter from "../components/SiteFooter.vue";
import SiteHeader from "../components/SiteHeader.vue";
import { ADMIN_PASSWORD_MIN, type ConfigFileName } from "../config/checks";
import type { Problem } from "../config/json";
import {
  checkPackage, type DeviceIdentity, deviceFile, deviceName, identityFrom, type InputFile,
  isDeviceNameShort, isNamePart, appsWithoutSigner, openDrives, sortFiles, templateProblems, wallpaperName, wifiOf,
} from "../config/package";
import { newSchoolKey } from "../config/school-key";
import { dataOf, readPasswords, readWifi, type Topic, TOPIC_FILES, type Wifi, writePasswords, writeSchoolKey, writeWifi } from "../config/topics";
import { writeZip } from "../config/zip";
import { demoApk, demoConnector, demoFiles, type Scenario, SCENARIOS } from "../installer/demo";
import { addEntry, type InventoryEntry, nextNumber } from "../installer/inventory";
import { isWholeName, nextFree } from "../installer/names";
import { type Channel, loadApk, loadReleases, looksLikeApk, type Releases } from "../installer/release";
import { StepFailure } from "../installer/failure";
import { addRights, type Right, setUpTablet } from "../installer/rights";
import { type SetupInput, SetupRun, type StepEvent, STEPS } from "../installer/run";
import { Station, type StationRow } from "../installer/station";
import { type Way, WAY_TEXTS, WAYS } from "../installer/ways";
import { type ConnectPhase, ConnectionError, type ConnectionProblem, type StationConnector, type Tablet, type TabletConnector } from "../tablet/tablet";

/** The way the address names. Null: the choice. The simulated tablet and a file of a developer need the cable. */
function wayOf(address: string): Way | null {
  const query = new URLSearchParams(address);
  return WAYS.find((it) => query.has(it)) ?? (query.has("demo") || query.has("apk") ? "cable" : null);
}

const MISSING = ["key", "password", "mainPassword", "device", "files", "app", "saved", "tablet"] as const;
type Missing = (typeof MISSING)[number];

/** The page asks for a password that is missing, so that is no mistake in a file. */
const isForgottenPassword = (it: Problem): boolean => it.file === "admin.json" && (it.code === "missing_file" || it.code === "missing_key");

const allWaiting = (): StepRows =>
  Object.fromEntries(STEPS.map((step) => [step, { state: "waiting", progress: null }])) as StepRows;

/** A file as it was loaded. Raw, so that Vue does not wrap the bytes. It lives only in this page's memory. */
interface Loaded {
  name: string;
  bytes: Uint8Array;
  /** Made with a form of this page, not chosen as a file. */
  made?: boolean;
}

export default defineComponent({
  name: "InstallPage",
  components: { AdviceBox, AppIcon, BasicsForm, ConceptNote, DeviceCard, FilesCard, InventoryCard, QrPanel, RightsPanel, SiteFooter, SiteHeader, StationPanel, StepList, TickBox, TopicList, WayChoice },
  data: () => ({
    scenarios: SCENARIOS,
    demo: new URLSearchParams(location.search).has("demo"),
    path: location.pathname,
    /** What the address says about the way on show. */
    query: location.search,
    /** Milliseconds per command of the simulated tablet. The tests set it to 1. */
    demoDelay: Number(new URLSearchParams(location.search).get("delay") ?? 250) || 250,
    scenario: "ok" as Scenario,
    way: wayOf(location.search),
    hasUsb: "usb" in navigator,
    secure: window.isSecureContext,

    loaded: {} as Partial<Record<ConfigFileName, Loaded>>,
    picture: null as Loaded | null,
    notes: [] as string[],
    identity: { room: "", number: "", role: "pupil" } as DeviceIdentity,
    password: { first: "", again: "" } as Password,
    mainPassword: { first: "", again: "" } as Password,
    wifi: { ssid: "", password: "", hidden: false } as Wifi,
    /** Whose key was made here and is saved nowhere yet. No tablet gets one before that: all devices need the same. */
    fresh: [] as Topic[],
    /** The loaded settings have no key for the classroom. Only a person knows whether other tablets have none either. */
    asksForKey: false,

    releases: {} as Releases,
    signer: "",
    chosenChannel: null as Channel | null,
    releasesRead: false,
    releaseFailed: false,
    /** For developers: an app file from the own disk. */
    choosesApk: new URLSearchParams(location.search).has("apk"),
    ownApk: null as Loaded | null,
    ownApkWrong: false,

    connector: null as (TabletConnector & StationConnector) | null,
    connecting: null as AbortController | null,
    phase: null as ConnectPhase | null,
    connectionProblem: null as ConnectionProblem | null,
    tablet: null as Tablet | null,

    /** The missing rights of a connected tablet that is set up already. Null: a tablet for a setup. */
    toAdd: null as Right[] | null,
    /** The model of the tablet whose rights were just added. */
    rightsDone: "",

    /** Many tablets, one after the other or several at the same time. */
    many: false,
    station: null as Station | null,
    stationRows: [] as readonly StationRow[],
    /** The names this page has given out. */
    given: [] as string[],
    /** The name of a tablet that was given up. */
    freed: "",
    /** Loaded once for all tablets of the station. */
    stationApk: null as Promise<Uint8Array> | null,

    run: null as SetupRun | null,
    steps: allWaiting(),
    running: false,
    failure: null as StepFailure | null,
    doneAs: "",
    /** The tablet that was just set up still waits for these. */
    missingSwitches: [] as string[],
    inventory: [] as InventoryEntry[],
    unsaved: false,
  }),
  computed: {
    /** The files for the tablet. device.json always comes from the form. */
    files(): Map<ConfigFileName, Uint8Array> {
      return this.filesFor(this.identity);
    },
    pictureName(): string | null {
      return wallpaperName(this.files);
    },
    problems(): Problem[] {
      const template = this.loaded["device.json"];
      return [
        ...(template ? templateProblems(template.bytes) : []),
        ...checkPackage(this.files, this.picture?.bytes ?? null).filter((it) => it.file !== "device.json"),
      ];
    },
    rows(): LoadedRow[] {
      const rows: LoadedRow[] = Object.entries(this.loaded).filter(([, file]) => !file.made).map(([key, file]) => ({
        key, name: file.name, target: key as ConfigFileName, problems: this.problems.filter((it) => it.file === key && !isForgottenPassword(it)),
      }));
      if (this.picture && !this.picture.made) rows.push({ key: "picture", name: this.picture.name, target: null, problems: [] });
      return rows;
    },
    appsWithoutSigner(): string[] {
      const file = this.loaded["android.json"];
      return file ? appsWithoutSigner(file.bytes) : [];
    },
    openDrives(): string[] {
      const file = this.loaded["netdrives.json"];
      return file ? openDrives(file.bytes) : [];
    },
    fileNotes(): string[] {
      const t = this.$t.install;
      return [
        ...(this.loaded["admin.json"] && !this.loaded["admin.json"].made && !this.loaded["classroom.json"] ? [t.noSchoolKey] : []),
        ...(this.picture && this.loaded["desktop.json"] && !this.pictureName ? [t.pictureUnused] : []),
        ...(this.picture && !this.loaded["desktop.json"] ? [t.pictureUnused] : []),
        ...(this.appsWithoutSigner.length && this.loaded["server.json"] ? [this.$t.install.noSigner(this.appsWithoutSigner)] : []),
        ...(this.openDrives.length ? [this.$t.install.openDrives(this.openDrives)] : []),
        ...this.notes,
      ];
    },
    title(): string {
      return this.way ? this.$t.install.withWay(WAY_TEXTS[this.$lang].title[this.way]) : this.$t.install.title;
    },
    name(): string {
      return deviceName(this.identity);
    },
    nameUsed(): boolean {
      if (this.many) return this.usedNames.has(this.name);
      return !this.doneAs && this.inventory.some((it) => it.name === this.name && it.serial !== this.tablet?.info.serial);
    },
    usedNames(): Set<string> {
      return new Set([...this.given, ...this.inventory.map((it) => it.name)]);
    },
    wifiForQr(): ReturnType<typeof wifiOf> {
      const network = this.loaded["network.json"];
      return network && !this.problemText("network.json") ? wifiOf(network.bytes) : null;
    },
    isWhole(): boolean {
      return isWholeName(this.identity);
    },
    channels(): Channel[] {
      return Object.keys(this.releases) as Channel[];
    },
    missing(): Missing[] {
      const { room, number } = this.identity;
      const qr = this.way === "qr";
      const named = isNamePart(room) && isNamePart(number) && isDeviceNameShort(this.identity);
      const passwords = readPasswords(this.loaded["admin.json"]?.bytes ?? null);
      const present: Record<Missing, boolean> = {
        key: !this.asksForKey,
        password: passwords.admin !== "",
        mainPassword: passwords.main !== "",
        files: this.problems.every(isForgottenPassword),
        // What a QR code does not say the tablet asks for.
        device: named || (qr && !number.trim() && (!room.trim() || isNamePart(room))),
        app: qr ? this.channels.length > 0 && this.signer !== "" : this.demo || this.ownApk !== null || this.channels.length > 0,
        saved: this.demo || !this.fresh.length,
        tablet: qr || this.many || this.tablet !== null,
      };
      return MISSING.filter((it) => !present[it]);
    },
    channel(): Channel {
      return this.chosenChannel ?? this.channels[0] ?? "stable";
    },
    /** Chosen although there is a stable version. As long as there is none every tablet gets the testing one, and the stable one later. */
    staysOnTesting(): boolean {
      return this.channel === "testing" && this.releases.stable !== undefined;
    },
    canSave(): boolean {
      return Object.keys(this.loaded).some((name) => name !== "device.json");
    },
    root(): URL {
      return new URL(this.$lang === "de" ? "../../" : "../", location.href);
    },
    /** The address of a channel stays the same. */
    qrApk(): URL | null {
      const release = this.releases[this.channel];
      return release ? new URL(`apk/guppy-${this.channel}.apk`, this.root) : null;
    },
    /** Everything is entered: now the settings have to be saved, once. */
    mustSave(): boolean {
      return this.missing.includes("saved") && !this.missing.some((it) => ["key", "password", "mainPassword", "device", "files"].includes(it));
    },
    /** The files and the name must not change under a setup that has begun. */
    locked(): boolean {
      return this.running || this.doneAs !== "" || this.station !== null;
    },
    canUseUsb(): boolean {
      return this.demo || (this.hasUsb && this.secure);
    },
    nextName(): string {
      return deviceName({ ...this.identity, number: nextNumber(this.identity.number) });
    },
    /** For screen readers. The visible texts come and go, and a new element is often not read out. */
    message(): string {
      const t = this.$t.install;
      if (this.connecting) return this.phase ? t.phases[this.phase] : "";
      if (this.running) return "";
      if (this.rightsDone) return `${this.$t.rights.done(this.rightsDone)} ${this.$t.rights.doneText}`;
      if (this.toAdd && !this.failure) return this.toAdd.length ? this.$t.rights.found : this.$t.rights.complete;
      if (this.doneAs) return `${this.doneTitle} ${this.doneText}`;
      return this.tablet && !this.failure ? `${t.connected}: ${this.tablet.info.model}` : "";
    },
    doneTitle(): string {
      return this.$t.install.done(this.doneAs);
    },
    doneText(): string {
      const t = this.$t.install;
      // A newer app may name a switch that this page does not know.
      const names = this.missingSwitches.map((it) => (Object.hasOwn(t.switches, it) ? t.switches[it as keyof typeof t.switches] : t.someSwitch));
      return names.length ? `${t.doneText} ${t.canFollow([...new Set(names)])}` : t.doneText;
    },
    /** A lost cable needs a new connection before the next try. */
    lostTablet(): boolean {
      return this.run !== null && this.tablet === null && !this.running && this.doneAs === "";
    },
  },
  watch: {
    identity: { deep: true, handler: "forgetRun" },
    name: "nameTyped",
    connecting: "keepFocus",
    running: "keepFocus",
    doneAs: "keepFocus",
    tablet: "keepFocus",
  },
  async mounted() {
    window.addEventListener("beforeunload", this.beforeUnload);
    window.addEventListener("popstate", this.followAddress);
    await this.startClassroom();
    if (this.demo) await this.startDemo();
    else await this.readReleases();
  },
  beforeUnmount() {
    window.removeEventListener("beforeunload", this.beforeUnload);
    window.removeEventListener("popstate", this.followAddress);
    this.station?.stop();
  },
  methods: {
    beforeUnload(event: BeforeUnloadEvent): void {
      if (this.running || this.station?.isBusy || (this.unsaved && !this.demo)) event.preventDefault();
    },

    /** The button that was pressed gives way to the next one: the keyboard goes on there, not at the top. */
    async keepFocus(): Promise<void> {
      await this.$nextTick();
      if (document.activeElement !== document.body) return;
      const buttons = (this.$refs.actions as HTMLElement).querySelectorAll<HTMLButtonElement>("button:enabled");
      (this.toAdd ? document.querySelector<HTMLElement>("[data-testid=add-rights]") : buttons[0])?.focus({ preventScroll: true });
    },

    // --- Files

    filesFor(identity: DeviceIdentity): Map<ConfigFileName, Uint8Array> {
      const files = new Map<ConfigFileName, Uint8Array>([["device.json", deviceFile(identity, this.loaded["device.json"]?.bytes, this.staysOnTesting)]]);
      for (const [name, file] of Object.entries(this.loaded)) if (name !== "device.json") files.set(name as ConfigFileName, file.bytes);
      return files;
    },
    async addFiles(files: File[]): Promise<void> {
      await this.takeFiles(await Promise.all(files.map(async (file) => ({
        name: file.name, bytes: new Uint8Array(await file.arrayBuffer()),
      }))));
    },
    async takeFiles(files: InputFile[]): Promise<void> {
      const sorted = await sortFiles(files);
      if (sorted.config.has("classroom.json")) this.fresh = this.fresh.filter((it) => it !== "classroom");
      if (sorted.config.has("server.json")) this.fresh = this.fresh.filter((it) => it !== "server");
      if (sorted.config.has("classroom.json")) this.asksForKey = false;
      else if (sorted.config.has("admin.json") && this.fresh.includes("classroom") && !this.demo) this.asksForKey = true;
      for (const [name, file] of sorted.config) {
        this.loaded = { ...this.loaded, [name]: markRaw({ ...file, made: false }) };
        if (name === "admin.json") {
          const { admin, main } = readPasswords(file.bytes);
          this.password = { first: admin, again: admin };
          this.mainPassword = { first: main, again: main };
        }
        if (name === "network.json") this.wifi = readWifi(file.bytes);
        if (name === "device.json") this.identity = { ...this.identity, ...identityFrom(file.bytes) };
      }
      if (sorted.picture) this.picture = markRaw(sorted.picture);
      this.notes = this.$t.install.sortNotes(sorted);
      this.forgetRun();
    },
    removeFile(key: string): void {
      if (key === "admin.json") this.password = this.mainPassword = { first: "", again: "" };
      if (key === "network.json") this.wifi = { ssid: "", password: "", hidden: false };
      if (key === "picture") this.picture = null;
      else {
        const { [key as ConfigFileName]: _removed, ...rest } = this.loaded;
        this.loaded = rest;
      }
      this.notes = [];
      this.forgetRun();
    },

    /** With the key that this page has made, or without the classroom. */
    answerKey(wanted: boolean): void {
      this.asksForKey = false;
      if (!wanted) this.changeFile("classroom.json", null);
    },
    /** The classroom is on from the start, so the page makes the key. A browser that cannot leaves it off. */
    async startClassroom(): Promise<void> {
      const key = await newSchoolKey().catch(() => "");
      if (!key || this.loaded["classroom.json"]) return;
      this.changeFile("classroom.json", writeSchoolKey(key));
      this.fresh.push("classroom");
    },
    problemText(name: ConfigFileName): string {
      return this.problems.filter((it) => it.file === name && !isForgottenPassword(it)).map((it) => this.$lang === "de" ? it.de : it.en).join(" ");
    },
    /** What a form has made of a file. Null: back to the standard. */
    changeFile(name: ConfigFileName, bytes: Uint8Array | null): void {
      if (!bytes) this.fresh = this.fresh.filter((it) => TOPIC_FILES[it] !== name);
      if (name === "classroom.json") this.asksForKey = false;
      const { [name]: before, ...rest } = this.loaded;
      const { version: _version, ...content } = dataOf(name, bytes);
      this.loaded = bytes && Object.keys(content).length
        ? { ...rest, [name]: markRaw({ name: before?.name ?? name, bytes, made: before ? before.made : true }) } : rest;
      this.forgetRun();
    },
    /** In the words of the form; those of the file name its keys. */
    passwordProblem(which: "password" | "mainPassword"): string {
      const { first } = this[which];
      if (!first) return "";
      if (!first.trim() || [...first].length < ADMIN_PASSWORD_MIN) return this.$t.basics.passwordShort(ADMIN_PASSWORD_MIN);
      return which === "mainPassword" && first === this.password.first ? this.$t.basics.passwordSame : "";
    },
    typePassword(which: "password" | "mainPassword", typed: Password): void {
      this[which] = typed;
      const [admin, main] = [this.password, this.mainPassword].map(({ first, again }) => (first === again ? first : ""));
      this.changeFile("admin.json", writePasswords({ admin: admin!, main: main! }));
    },
    typeWifi(wifi: Wifi): void {
      this.wifi = wifi;
      this.changeFile("network.json", writeWifi(wifi));
    },
    async choosePicture(file: File | null): Promise<void> {
      this.picture = file && markRaw({ name: file.name, bytes: new Uint8Array(await file.arrayBuffer()), made: true });
      this.forgetRun();
    },
    /** Everything but device.json, which belongs to one tablet. */
    saveAll(): void {
      const files = Object.entries(this.loaded).filter(([name]) => name !== "device.json").map(([name, file]) => ({ name, bytes: file.bytes }));
      if (this.picture && this.pictureName) files.push({ name: this.pictureName, bytes: this.picture.bytes });
      const link = document.createElement("a");
      link.href = URL.createObjectURL(new Blob([writeZip(files, new Date())], { type: "application/zip" }));
      link.download = this.$t.install.saveName;
      link.click();
      setTimeout(() => URL.revokeObjectURL(link.href), 10_000);
      this.fresh = [];
    },

    // --- The app

    async readReleases(): Promise<void> {
      try {
        ({ releases: this.releases, signer: this.signer } = await loadReleases(this.root));
        this.releaseFailed = false;
      } catch {
        this.releaseFailed = true;
      }
      this.releasesRead = true;
    },
    chooseChannel(event: Event): void {
      this.chosenChannel = (event.target as HTMLSelectElement).value as Channel;
      this.forgetRun();
    },
    async chooseApk(event: Event): Promise<void> {
      const input = event.target as HTMLInputElement;
      const file = input.files?.[0];
      input.value = "";
      if (!file) return;
      const bytes = new Uint8Array(await file.arrayBuffer());
      this.ownApkWrong = !looksLikeApk(bytes);
      this.ownApk = this.ownApkWrong ? null : markRaw({ name: file.name, bytes });
      this.forgetRun();
    },
    async apk(): Promise<Uint8Array> {
      if (this.demo) return demoApk();
      if (this.ownApk) return this.ownApk.bytes;
      return loadApk(this.root, this.releases[this.channel]!);
    },

    // --- The tablet

    async connect(): Promise<void> {
      if (this.connecting) return;
      const stop = new AbortController();
      this.connecting = markRaw(stop);
      this.connectionProblem = null;
      this.rightsDone = "";
      try {
        const tablet = await (await this.usb()).connect((phase) => (this.phase = phase), stop.signal);
        if (tablet) {
          // A setup that was interrupted goes on. What cannot be read here shows up in the first step.
          this.toAdd = this.run ? null : await setUpTablet(tablet).catch(() => null);
          this.connected(tablet);
        }
      } catch (error) {
        this.connectionProblem = error instanceof ConnectionError ? error.problem : "protocol";
      } finally {
        this.connecting = null;
        this.phase = null;
      }
    },
    async usb(): Promise<TabletConnector & StationConnector> {
      if (!this.connector) {
        const { WebUsbConnector } = await import("../tablet/webusb");
        this.connector = markRaw(new WebUsbConnector(navigator.usb));
      }
      return this.connector;
    },
    connected(tablet: Tablet): void {
      this.tablet = markRaw(tablet);
      void tablet.disconnected.then(() => {
        if (this.tablet === tablet) this.tablet = this.toAdd = null;
      });
      if (!this.run) return;
      if (this.run.reconnect(tablet)) void this.setUp();
      else this.failure = markRaw(new StepFailure("otherTablet"));
    },
    async disconnect(): Promise<void> {
      const tablet = this.tablet;
      this.tablet = null;
      this.toAdd = null;
      this.forgetRun();
      await tablet?.close();
    },

    // --- The station

    async startStation(): Promise<void> {
      if (this.station || this.missing.length) return;
      const station = new Station(await this.usb(), {
        takeName: () => this.takeName(),
        input: (identity) => this.inputFor(identity),
        changed: (rows) => (this.stationRows = markRaw([...rows])),
        done: ({ identity, model, serial, version }) => {
          this.inventory = addEntry(this.inventory, { name: deviceName(identity!), model, serial, version, date: new Date() });
          this.unsaved = true;
        },
      });
      this.station = markRaw(station);
      this.stationRows = [];
      await station.start();
    },
    stopStation(): void {
      this.station?.stop();
      this.station = null;
      // Their number stays, with the button for the list.
      this.stationRows = this.stationRows.filter((it) => it.state === "done");
      this.stationApk = null;
      this.freed = "";
    },
    async addToStation(): Promise<void> {
      this.connectionProblem = null;
      try {
        await this.station?.add();
      } catch (error) {
        this.connectionProblem = error instanceof ConnectionError ? error.problem : "protocol";
      }
    },
    /** The shown name goes to the tablet that is allowed first, and the number counts on. */
    takeName(): DeviceIdentity | null {
      const identity = { ...this.identity };
      if (!isWholeName(identity) || this.usedNames.has(deviceName(identity))) return null;
      this.given.push(deviceName(identity));
      this.identity = nextFree(identity, this.usedNames);
      return identity;
    },
    async inputFor(identity: DeviceIdentity): Promise<SetupInput> {
      this.stationApk ??= this.apk();
      // The next one tries again.
      this.stationApk.catch(() => (this.stationApk = null));
      return { apk: await this.stationApk, versionCode: this.versionCode(), files: this.filesFor(identity), wallpaper: this.pictureName ? this.picture!.bytes : null };
    },
    versionCode(): number | undefined {
      return this.demo || this.ownApk ? undefined : this.releases[this.channel]?.code;
    },
    giveUp(key: string): void {
      const identity = this.station?.giveUp(key);
      if (!identity) return;
      this.freed = deviceName(identity);
      this.given = this.given.filter((it) => it !== this.freed);
      this.identity = identity;
    },
    /** A tablet may be waiting for it. */
    nameTyped(): void {
      if (this.station && isWholeName(this.identity) && !this.usedNames.has(this.name)) void this.station.named();
    },
    /** A new room starts at the number that somebody types. */
    changeIdentity(identity: DeviceIdentity): void {
      this.identity = this.station && identity.room !== this.identity.room ? { ...identity, number: "" } : identity;
    },

    // --- The setup

    /** After a change of the files or the name everything starts at the first step. */
    forgetRun(): void {
      if (this.locked) return;
      this.run = null;
      this.failure = null;
      this.steps = allWaiting();
    },
    async setUp(): Promise<void> {
      const tablet = this.tablet;
      if (this.running || !tablet) return;
      this.running = true;
      if (this.failure?.code === "otherTablet") this.run = null;
      this.failure = null;
      try {
        if (!this.run) {
          this.releaseFailed = false;
          const input = { apk: await this.apk(), versionCode: this.versionCode(), files: this.files, wallpaper: this.pictureName ? this.picture!.bytes : null };
          this.steps = allWaiting();
          this.run = markRaw(new SetupRun(tablet, input, (event) => this.onStep(event)));
        }
        if (await this.run.run()) this.finished(tablet, this.run);
      } catch {
        this.releaseFailed = true;
      } finally {
        this.running = false;
      }
    },
    async completeRights(): Promise<void> {
      const tablet = this.tablet;
      if (this.running || !tablet) return;
      this.running = true;
      this.failure = null;
      const failure = await (this.demo ? addRights(tablet, this.demoDelay * 4) : addRights(tablet));
      this.running = false;
      if (failure) {
        this.failure = markRaw(failure);
        return;
      }
      this.rightsDone = tablet.info.model;
      this.tablet = this.toAdd = null;
      void tablet.close();
    },
    onStep(event: StepEvent): void {
      this.steps[event.step] = { state: event.state, progress: event.progress };
      this.failure = event.failure ? markRaw(event.failure) : null;
      if (event.failure?.code === "disconnected") this.tablet = null;
    },
    finished(tablet: Tablet, { version, missingSwitches }: Pick<SetupRun, "version" | "missingSwitches">): void {
      const { serial, model } = tablet.info;
      this.inventory = addEntry(this.inventory, { name: this.name, model, serial, version, date: new Date() });
      this.unsaved = true;
      this.missingSwitches = missingSwitches;
      this.doneAs = this.name;
      this.tablet = null;
      void tablet.close();
    },
    saveList(): void {
      (this.$refs.inventoryCard as InstanceType<typeof InventoryCard>).download();
    },
    /** An earlier list goes on: its names count as used. */
    loadInventory(entries: InventoryEntry[]): void {
      this.inventory = this.inventory.reduce(addEntry, entries);
    },
    /** What was typed stays: both ways need nearly the same. */
    async chooseWay(way: Way | null): Promise<void> {
      if (this.locked || this.connecting) return;
      this.query = way ? `?${way}` : "";
      history.pushState(null, "", this.path + this.query);
      await this.showWay(way);
    },
    /** Back and forward in the browser. A setup under way stays. */
    async followAddress(): Promise<void> {
      const way = wayOf(location.search);
      if (way === this.way) return;
      if (this.locked || this.connecting) history.pushState(null, "", this.path + this.query);
      else {
        this.query = location.search;
        await this.showWay(way);
      }
    },
    async showWay(way: Way | null): Promise<void> {
      if (this.way === "cable" && this.tablet) await this.disconnect();
      this.way = way;
      await this.$nextTick();
      scrollTo(0, 0);
      (this.$refs.title as HTMLElement).focus({ preventScroll: true });
    },
    next(): void {
      this.doneAs = "";
      this.identity = { ...this.identity, number: nextNumber(this.identity.number) };
      this.forgetRun();
    },

    // --- The demo

    async startDemo(): Promise<void> {
      this.connector = markRaw(demoConnector(this.scenario, this.demoDelay));
      this.identity = { room: "r204", number: "01", role: "pupil" };
      await this.takeFiles(demoFiles());
      // As if somebody had typed it.
      this.loaded = Object.fromEntries(Object.entries(this.loaded).map(([name, it]) => [name, markRaw({ ...it, made: true })]));
    },
    async changeScenario(): Promise<void> {
      await this.disconnect();
      this.connector = markRaw(demoConnector(this.scenario, this.demoDelay));
    },
  },
});
</script>

<template>
  <div class="on-navy bg-navy text-light print:hidden">
    <SiteHeader page="install" />
  </div>

  <main id="main">
    <div class="on-navy bg-navy text-light print:hidden">
      <div class="wrap-page pt-4 pb-10">
        <a v-if="way && !demo" :href="path" class="-ml-2 mb-2 inline-flex min-h-12 items-center gap-2 rounded-full px-2 font-semibold text-mist no-underline hover:bg-white/10 hover:text-light" data-testid="other-way" @click.exact.prevent="chooseWay(null)"><AppIcon name="arrow_back" class="size-5" />{{ $t.install.otherWay }}</a>
        <h1 ref="title" tabindex="-1" class="mb-2 text-4xl font-extrabold outline-none sm:text-5xl">{{ title }}</h1>
        <p v-if="way" class="flex max-w-3xl items-start gap-2 text-lg text-mist"><AppIcon name="lock" class="mt-0.5" />{{ $t.install.lead }}</p>
        <p v-else class="max-w-3xl text-lg text-mist">{{ $t.install.choose }}</p>
        <ConceptNote class="mt-3" />
      </div>
    </div>

    <WayChoice v-if="!way" class="wrap-page mt-6" @choose="chooseWay" />
    <div v-else class="wrap-page mt-6 grid grid-cols-1 gap-4">
      <div v-if="demo" class="flex flex-wrap items-center gap-x-4 gap-y-3 rounded-3xl bg-primary-container p-4 text-on-primary-container sm:px-6" data-testid="demo">
        <AppIcon name="science" />
        <p class="grow basis-60"><strong>{{ $t.install.demoOn }}</strong><br>{{ $t.install.demoText }}</p>
        <label class="flex flex-wrap items-center gap-2 text-sm font-semibold">{{ $t.install.demoScenario }}
          <select v-model="scenario" class="min-h-12 w-full max-w-72 rounded-lg border border-outline bg-surface-low px-3 text-base font-normal text-on-surface" :disabled="running || connecting !== null" @change="changeScenario">
            <option v-for="it in scenarios" :key="it" :value="it">{{ $t.install.scenarios[it] }}</option>
          </select>
        </label>
        <a href="./" class="btn border border-current">{{ $t.install.demoEnd }}</a>
      </div>
      <div v-else-if="way === 'cable' && !canUseUsb" class="flex flex-wrap items-center gap-4 rounded-3xl bg-error-container p-5 text-on-error-container" data-testid="unsupported">
        <AppIcon name="warning" />
        <p class="grow basis-60">{{ secure ? $t.install.unsupported : $t.install.insecure }}</p>
        <a href="?demo" class="btn border border-current">{{ $t.common.demo }}</a>
      </div>

      <FilesCard class="print:hidden" :line="$t.install.again" :hint="$t.install.againText" :rows="rows" :notes="fileNotes" :disabled="locked" @add="addFiles" @remove="removeFile" />
      <section v-if="asksForKey" class="rounded-3xl bg-primary-container p-5 text-on-primary-container sm:p-6 print:hidden" role="alert" data-testid="key-question">
        <p class="mb-1 flex items-start gap-2 text-lg font-semibold"><AppIcon name="school" />{{ $t.install.keyMissing }}</p>
        <p class="mb-4">{{ $t.install.keyQuestion }}</p>
        <div class="flex flex-wrap gap-3">
          <button type="button" class="btn-filled" data-testid="key-new" @click="answerKey(true)">{{ $t.install.keyNew }}</button>
          <button type="button" class="btn border border-current" data-testid="key-none" @click="answerKey(false)">{{ $t.install.keyNone }}</button>
        </div>
      </section>

      <div class="grid grid-cols-1 items-start gap-4 lg:grid-cols-[1.2fr_1fr]">
        <section class="card grid grid-cols-1 gap-6 print:hidden" aria-labelledby="basics-title">
          <h2 id="basics-title" class="text-xl">{{ $t.basics.title }}</h2>
          <BasicsForm part="password" :password="password" :problem="passwordProblem('password')" :disabled="locked" @update:password="typePassword('password', $event)" />
          <BasicsForm part="mainPassword" :password="mainPassword" :problem="passwordProblem('mainPassword')" :disabled="locked" @update:password="typePassword('mainPassword', $event)" />
          <DeviceCard :model-value="identity" :used="nameUsed" :disabled="locked && !station" @update:model-value="changeIdentity" />
          <BasicsForm part="wifi" :wifi="wifi" :problem="problemText('network.json')" :disabled="locked" @update:wifi="typeWifi" />
        </section>

        <section class="card lg:sticky lg:top-4 print:static print:p-0" aria-labelledby="setup-title">
          <h2 id="setup-title" class="mb-3 text-xl print:hidden">{{ way === "qr" ? $t.install.code : $t.install.connectAndSetUp }}</h2>
          <details v-if="way === 'cable'" class="mb-4 border-b border-outline-variant pb-4">
            <summary class="cursor-pointer font-semibold">{{ $t.install.prepare }}</summary>
            <ol class="mt-3 grid gap-2 text-sm">
              <li v-for="(step, index) in $t.install.prepareSteps" :key="step" class="flex gap-3">
                <span class="grid size-6 shrink-0 place-items-center rounded-full bg-surface-high font-semibold" aria-hidden="true">{{ index + 1 }}</span>{{ step }}
              </li>
            </ol>
          </details>

          <div v-if="!demo && releasesRead && !(choosesApk && ownApk && way === 'cable') && (channels.length !== 1 || channel !== 'stable' || releaseFailed)" class="mb-4 border-b border-outline-variant pb-4 print:hidden">
            <label v-if="channels.length > 1" class="flex flex-wrap items-center gap-3">
              <span class="font-semibold">{{ $t.install.app }}</span>
              <select :value="channel" class="min-h-12 max-w-full rounded-lg border border-outline bg-transparent px-3" :disabled="locked" @change="chooseChannel">
                <option v-for="it in channels" :key="it" :value="it" class="bg-surface-low">{{ releases[it]!.version }} ({{ $t.install.channels[it] }})</option>
              </select>
            </label>
            <p v-if="channels.length && channel !== 'stable'" class="flex items-start gap-2 not-first:mt-3" data-testid="channel"><AppIcon name="science" class="text-primary" />{{ $t.install.aboutChannel[channel] }}</p>
            <p v-else-if="!channels.length && !releaseFailed" data-testid="no-app">{{ $t.install.noRelease }}</p>
            <p v-if="releaseFailed" class="mt-2 flex flex-wrap items-center gap-3 text-error" role="alert">
              {{ $t.install.releaseError }}<button type="button" class="btn-tonal" @click="readReleases">{{ $t.install.retry }}</button>
            </p>
          </div>
          <div v-if="choosesApk && way === 'cable'" class="mb-4 border-b border-outline-variant pb-4">
            <label class="btn-tonal has-focus-visible:outline-3 has-focus-visible:outline-primary" :class="{ 'opacity-60': locked }">
              <AppIcon name="android" />{{ ownApk?.name ?? $t.install.chooseApk }}
              <input type="file" accept=".apk" class="sr-only" data-testid="apk" :disabled="locked" @change="chooseApk">
            </label>
            <p v-if="ownApkWrong" class="mt-2 text-sm text-error">{{ $t.install.notApk }}</p>
          </div>

          <TickBox v-if="way === 'cable'" v-model="many" class="mb-4" :label="$t.station.many" :disabled="locked || connecting !== null || tablet !== null" data-testid="many" />
          <template v-if="way === 'cable' && !many">
            <div
              v-if="doneAs" class="mb-4 rounded-2xl bg-success-container p-4 text-on-success-container" data-testid="done"
            >
              <p class="flex items-center gap-2 text-lg font-semibold"><AppIcon name="check_circle" />{{ doneTitle }}</p>
              <p>{{ doneText }}</p>
            </div>
            <div v-else-if="tablet" class="mb-4 flex items-center gap-3 rounded-2xl bg-surface p-3" data-testid="tablet">
              <AppIcon name="tablet_android" class="text-primary" />
              <div class="min-w-0 grow">
                <p class="truncate font-semibold">{{ tablet.info.model }}</p>
                <p class="text-sm text-on-surface-variant">{{ $t.install.android(tablet.info.androidRelease) }} · {{ $t.install.serial }} {{ tablet.info.serial }}</p>
              </div>
              <button v-if="!running" type="button" class="btn min-h-12 px-4 text-primary hover:bg-surface-high" @click="disconnect">{{ $t.install.otherTablet }}</button>
            </div>

            <div v-if="rightsDone" class="mb-4 rounded-2xl bg-success-container p-4 text-on-success-container" data-testid="rights-done">
              <p class="flex items-center gap-2 text-lg font-semibold"><AppIcon name="check_circle" />{{ $t.rights.done(rightsDone) }}</p>
              <p>{{ $t.rights.doneText }}</p>
            </div>
            <RightsPanel v-if="toAdd" :missing="toAdd" :running="running" @add="completeRights" />
            <StepList v-else :rows="steps" />

            <AdviceBox
              v-if="failure" class="mt-4" :advice="$t.install.failures[failure.code]" :problems="failure.problems" :report="failure.output"
              data-testid="failure" :data-code="failure.code"
            />
            <AdviceBox v-if="connectionProblem" class="mt-4" :advice="$t.install.connection[connectionProblem]" data-testid="connection-problem" />
          </template>
          <div v-if="mustSave && !running" class="mb-4 rounded-2xl bg-primary-container p-4 text-on-primary-container" data-testid="save-first">
            <p class="mb-1 flex items-center gap-2 font-semibold"><AppIcon name="key" />{{ $t.install.saveFirst }}</p>
            <p class="mb-3 text-sm">{{ $t.install.saveFirstText }}</p>
            <button type="button" class="btn-filled" data-testid="save-now" @click="saveAll"><AppIcon name="download" />{{ $t.topics.save }}</button>
          </div>
          <StationPanel
            v-if="way === 'cable' && many" :rows="stationRows" :started="station !== null" :ready="canUseUsb && missing.length === 0" :next="isWhole ? name : ''" :taken="nameUsed" :freed="freed"
            :apk="qrApk" :signer="signer" :wifi="wifiForQr" @start="startStation" @stop="stopStation" @add="addToStation" @retry="station?.retry($event)" @give-up="giveUp" @save-list="saveList"
          />
          <AdviceBox v-if="many && connectionProblem" class="mt-4" :advice="$t.install.connection[connectionProblem]" />
          <div v-show="way === 'cable' && !many">
            <p class="sr-only" role="status" data-testid="message">{{ message }}</p>
            <div v-show="!toAdd" ref="actions" class="mt-5 flex flex-wrap items-center gap-3">
              <button v-if="doneAs" type="button" class="btn-filled" data-testid="next" @click="next">{{ $t.install.next(nextName) }}<AppIcon name="arrow_forward" /></button>
              <template v-else-if="connecting">
                <p class="flex grow items-center gap-3"><AppIcon :name="phase === 'approval' ? 'touch_app' : 'usb'" class="text-primary" />{{ phase ? $t.install.phases[phase] : "" }}</p>
                <button type="button" class="btn-outlined" @click="connecting.abort()">{{ $t.install.cancel }}</button>
              </template>
              <p v-else-if="running" class="flex items-center gap-2"><AppIcon name="cable" class="text-primary" />{{ $t.install.running }}</p>
              <template v-else>
                <button v-if="!tablet" type="button" class="btn-filled" data-testid="connect" :disabled="!canUseUsb" @click="connect">
                  <AppIcon name="usb" />{{ lostTablet ? $t.install.reconnect : $t.install.connect }}
                </button>
                <button v-else type="button" class="btn-filled" data-testid="start" :disabled="missing.length > 0" @click="setUp">
                  <AppIcon :name="failure ? 'refresh' : 'play_arrow'" />{{ failure ? $t.install.retry : $t.install.start }}
                </button>
              </template>
            </div>
          </div>
          <QrPanel
            v-if="way === 'qr'" :class="{ 'mt-5': mustSave }" :files="files" :identity="identity" :apk="qrApk" :signer="signer"
            :ready="missing.length === 0" @next="next"
          />
          <p v-if="!locked && !connecting && !toAdd && missing.length" class="mt-3 text-sm text-on-surface-variant print:hidden" data-testid="missing">
            {{ $t.install.notReady }} {{ missing.map((it) => $t.install.missing[it]).join(", ") }}
          </p>
        </section>
      </div>

      <TopicList class="print:hidden"
        :files="files" :picture="picture?.name ?? ''" :problems="problems" :fresh="fresh" :can-save="canSave" :disabled="locked"
        @change="changeFile" @picture="choosePicture" @made="fresh.push($event)" @save="saveAll"
      />
      <InventoryCard v-if="way === 'cable' && (!demo || inventory.length)" ref="inventoryCard" class="print:hidden" :entries="inventory" @saved="unsaved = false" @load="loadInventory" />
      <p class="px-2 text-on-surface-variant print:hidden">{{ $t.install.bookmarks }} <a class="link" href="../websites/">{{ $t.websites.title }}</a></p>
    </div>
  </main>
  <SiteFooter class="print:hidden" />
</template>
