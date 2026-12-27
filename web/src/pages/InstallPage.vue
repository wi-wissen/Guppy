<script lang="ts">
import { defineComponent, markRaw } from "vue";
import AppIcon from "../components/AppIcon.vue";
import AdviceBox from "../components/install/AdviceBox.vue";
import DeviceCard from "../components/install/DeviceCard.vue";
import FilesCard, { type LoadedRow } from "../components/install/FilesCard.vue";
import InventoryCard from "../components/install/InventoryCard.vue";
import RightsPanel from "../components/install/RightsPanel.vue";
import StepList, { type StepRows } from "../components/install/StepList.vue";
import LayoutCard from "../components/layout/LayoutCard.vue";
import SiteFooter from "../components/SiteFooter.vue";
import SiteHeader from "../components/SiteHeader.vue";
import type { ConfigFileName } from "../config/checks";
import type { Problem } from "../config/json";
import {
  checkPackage, type DeviceIdentity, deviceFile, deviceName, identityFrom, type InputFile,
  isDeviceNameShort, isNamePart, appsWithoutSigner, openDrives, sortFiles, templateProblems, wallpaperName,
} from "../config/package";
import { demoApk, demoConnector, demoFiles, type Scenario, SCENARIOS } from "../installer/demo";
import { addEntry, type InventoryEntry, nextNumber } from "../installer/inventory";
import { type Channel, loadApk, loadReleases, looksLikeApk, type Releases } from "../installer/release";
import { StepFailure } from "../installer/failure";
import { addRights, type Right, setUpTablet } from "../installer/rights";
import { SetupRun, type StepEvent, STEPS } from "../installer/run";
import { type ConnectPhase, ConnectionError, type ConnectionProblem, type Tablet, type TabletConnector } from "../tablet/tablet";

const MISSING = ["files", "device", "app", "tablet"] as const;
type Missing = (typeof MISSING)[number];

const allWaiting = (): StepRows =>
  Object.fromEntries(STEPS.map((step) => [step, { state: "waiting", progress: null }])) as StepRows;

/** A file as it was loaded. Raw, so that Vue does not wrap the bytes. It lives only in this page's memory. */
interface Loaded {
  name: string;
  bytes: Uint8Array;
}

export default defineComponent({
  name: "InstallPage",
  components: { AdviceBox, AppIcon, DeviceCard, FilesCard, InventoryCard, LayoutCard, RightsPanel, SiteFooter, SiteHeader, StepList },
  data: () => ({
    scenarios: SCENARIOS,
    demo: new URLSearchParams(location.search).has("demo"),
    /** Milliseconds per command of the simulated tablet. The tests set it to 1. */
    demoDelay: Number(new URLSearchParams(location.search).get("delay") ?? 250) || 250,
    scenario: "ok" as Scenario,
    hasUsb: "usb" in navigator,
    secure: window.isSecureContext,

    loaded: {} as Partial<Record<ConfigFileName, Loaded>>,
    picture: null as Loaded | null,
    notes: [] as string[],
    identity: { room: "", number: "", role: "pupil" } as DeviceIdentity,

    releases: {} as Releases,
    channel: "stable" as Channel,
    releasesRead: false,
    releaseFailed: false,
    ownApk: null as Loaded | null,
    ownApkWrong: false,

    connector: null as TabletConnector | null,
    connecting: null as AbortController | null,
    phase: null as ConnectPhase | null,
    connectionProblem: null as ConnectionProblem | null,
    tablet: null as Tablet | null,

    /** The missing rights of a connected tablet that is set up already. Null: a tablet for a setup. */
    toAdd: null as Right[] | null,
    /** The model of the tablet whose rights were just added. */
    rightsDone: "",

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
      const files = new Map<ConfigFileName, Uint8Array>([["device.json", deviceFile(this.identity, this.loaded["device.json"]?.bytes)]]);
      for (const [name, file] of Object.entries(this.loaded)) if (name !== "device.json") files.set(name as ConfigFileName, file.bytes);
      return files;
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
      const rows: LoadedRow[] = Object.entries(this.loaded).map(([key, file]) => ({
        key, name: file.name, target: key as ConfigFileName, problems: this.problems.filter((it) => it.file === key),
      }));
      if (this.picture) rows.push({ key: "picture", name: this.picture.name, target: null, problems: [] });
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
        ...(this.rows.length && !this.loaded["admin.json"] ? [t.adminMissing] : []),
        ...(this.picture && this.loaded["desktop.json"] && !this.pictureName ? [t.pictureUnused] : []),
        ...(this.picture && !this.loaded["desktop.json"] ? [t.pictureUnused] : []),
        ...(this.appsWithoutSigner.length ? [this.$t.install.noSigner(this.appsWithoutSigner)] : []),
        ...(this.openDrives.length ? [this.$t.install.openDrives(this.openDrives)] : []),
        ...this.notes,
      ];
    },
    name(): string {
      return deviceName(this.identity);
    },
    nameUsed(): boolean {
      return !this.doneAs && this.inventory.some((it) => it.name === this.name && it.serial !== this.tablet?.info.serial);
    },
    channels(): Channel[] {
      return Object.keys(this.releases) as Channel[];
    },
    missing(): Missing[] {
      const { room, number } = this.identity;
      const present: Record<Missing, boolean> = {
        files: this.problems.length === 0,
        device: isNamePart(room) && isNamePart(number) && isDeviceNameShort(this.identity),
        app: this.demo || this.ownApk !== null || this.channels.length > 0,
        tablet: this.tablet !== null,
      };
      return MISSING.filter((it) => !present[it]);
    },
    /** The files and the name must not change under a setup that has begun. */
    locked(): boolean {
      return this.running || this.doneAs !== "";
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
      const t = this.$t.install;
      return this.missingSwitches.length ? t.almostDone(this.doneAs) : t.done(this.doneAs);
    },
    doneText(): string {
      const t = this.$t.install;
      // A newer app may name a switch that this page does not know.
      const names = this.missingSwitches.map((it) => (Object.hasOwn(t.switches, it) ? t.switches[it as keyof typeof t.switches] : t.someSwitch));
      return names.length ? t.almostDoneText([...new Set(names)]) : t.doneText;
    },
    /** A lost cable needs a new connection before the next try. */
    lostTablet(): boolean {
      return this.run !== null && this.tablet === null && !this.running && this.doneAs === "";
    },
  },
  watch: {
    identity: { deep: true, handler: "forgetRun" },
    connecting: "keepFocus",
    running: "keepFocus",
    doneAs: "keepFocus",
    tablet: "keepFocus",
  },
  async mounted() {
    window.addEventListener("beforeunload", this.beforeUnload);
    if (this.demo) await this.startDemo();
    else await this.readReleases();
  },
  beforeUnmount() {
    window.removeEventListener("beforeunload", this.beforeUnload);
  },
  methods: {
    beforeUnload(event: BeforeUnloadEvent): void {
      if (this.running || (this.unsaved && !this.demo)) event.preventDefault();
    },

    /** The button that was pressed gives way to the next one: the keyboard goes on there, not at the top. */
    async keepFocus(): Promise<void> {
      await this.$nextTick();
      if (document.activeElement !== document.body) return;
      const buttons = (this.$refs.actions as HTMLElement).querySelectorAll<HTMLButtonElement>("button:enabled");
      (this.toAdd ? document.querySelector<HTMLElement>("[data-testid=add-rights]") : buttons[0])?.focus({ preventScroll: true });
    },

    // --- Files

    async addFiles(files: File[]): Promise<void> {
      await this.takeFiles(await Promise.all(files.map(async (file) => ({
        name: file.name, bytes: new Uint8Array(await file.arrayBuffer()),
      }))));
    },
    async takeFiles(files: InputFile[]): Promise<void> {
      const sorted = await sortFiles(files);
      for (const [name, file] of sorted.config) {
        this.loaded = { ...this.loaded, [name]: markRaw(file) };
        if (name === "device.json") this.identity = { ...this.identity, ...identityFrom(file.bytes) };
      }
      if (sorted.picture) this.picture = markRaw(sorted.picture);
      this.notes = this.$t.install.sortNotes(sorted);
      this.forgetRun();
    },
    removeFile(key: string): void {
      if (key === "picture") this.picture = null;
      else {
        const { [key as ConfigFileName]: _removed, ...rest } = this.loaded;
        this.loaded = rest;
      }
      this.notes = [];
      this.forgetRun();
    },

    arrange(bytes: Uint8Array): void {
      this.loaded = { ...this.loaded, "android.json": markRaw({ name: this.loaded["android.json"]?.name ?? "android.json", bytes }) };
      this.forgetRun();
    },

    // --- The app

    async readReleases(): Promise<void> {
      try {
        ({ releases: this.releases } = await loadReleases(new URL(this.$lang === "de" ? "../../" : "../", location.href)));
        this.channel = this.releases.stable ? "stable" : "testing";
        this.releaseFailed = false;
      } catch {
        this.releaseFailed = true;
      }
      this.releasesRead = true;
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
      return loadApk(new URL(this.$lang === "de" ? "../../" : "../", location.href), this.releases[this.channel]!);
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
    async usb(): Promise<TabletConnector> {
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
          const input = { apk: await this.apk(), files: this.files, wallpaper: this.pictureName ? this.picture!.bytes : null };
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
    /** An earlier list goes on: its names count as used. */
    loadInventory(entries: InventoryEntry[]): void {
      this.inventory = this.inventory.reduce(addEntry, entries);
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
    },
    async changeScenario(): Promise<void> {
      await this.disconnect();
      this.connector = markRaw(demoConnector(this.scenario, this.demoDelay));
    },
  },
});
</script>

<template>
  <div class="on-navy bg-navy text-light">
    <SiteHeader page="install" />
  </div>

  <main id="main">
    <div class="on-navy bg-navy text-light">
      <div class="wrap-page pt-4 pb-10">
        <h1 class="mb-2 text-4xl font-extrabold sm:text-5xl">{{ $t.install.title }}</h1>
        <p class="flex max-w-3xl items-start gap-2 text-lg text-mist"><AppIcon name="lock" class="mt-0.5" />{{ $t.install.lead }}</p>
      </div>
    </div>

    <div class="wrap-page mt-6 grid grid-cols-1 gap-4">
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
      <div v-else-if="!canUseUsb" class="flex flex-wrap items-center gap-4 rounded-3xl bg-error-container p-5 text-on-error-container" data-testid="unsupported">
        <AppIcon name="warning" />
        <p class="grow basis-60">{{ secure ? $t.install.unsupported : $t.install.insecure }}</p>
        <a href="?demo" class="btn border border-current">{{ $t.common.demo }}</a>
      </div>

      <details class="card" :open="!demo">
        <summary class="cursor-pointer text-xl font-semibold">{{ $t.install.prepare }}</summary>
        <ol class="mt-4 grid gap-2">
          <li v-for="(step, index) in $t.install.prepareSteps" :key="step" class="flex gap-3">
            <span class="grid size-7 shrink-0 place-items-center rounded-full bg-surface-high text-sm font-semibold" aria-hidden="true">{{ index + 1 }}</span>{{ step }}
          </li>
        </ol>
      </details>

      <div class="grid grid-cols-1 items-start gap-4 lg:grid-cols-2">
        <div class="grid grid-cols-1 gap-4">
          <FilesCard :rows="rows" :notes="fileNotes" :disabled="locked" @add="addFiles" @remove="removeFile" />
          <DeviceCard v-model="identity" :used="nameUsed" :disabled="locked" />
        </div>

        <section class="card lg:sticky lg:top-4" aria-labelledby="setup-title">
          <h2 id="setup-title" class="mb-4 text-xl">{{ $t.install.connectAndSetUp }}</h2>

          <div v-if="!demo && releasesRead" class="mb-4 border-b border-outline-variant pb-4">
            <label v-if="channels.length" class="flex flex-wrap items-center gap-3">
              <span class="font-semibold">{{ $t.install.app }}</span>
              <select v-model="channel" class="min-h-12 max-w-full rounded-lg border border-outline bg-transparent px-3" :disabled="locked" @change="forgetRun">
                <option v-for="it in channels" :key="it" :value="it" class="bg-surface-low">{{ releases[it]!.version }} ({{ $t.install.channels[it] }})</option>
              </select>
            </label>
            <template v-else-if="!releaseFailed">
              <p class="mb-2">{{ $t.install.noRelease }}</p>
              <label class="btn-tonal has-focus-visible:outline-3 has-focus-visible:outline-primary" :class="{ 'opacity-60': locked }">
                <AppIcon name="android" />{{ ownApk?.name ?? $t.install.chooseApk }}
                <input type="file" accept=".apk" class="sr-only" data-testid="apk" :disabled="locked" @change="chooseApk">
              </label>
              <p v-if="ownApkWrong" class="mt-2 text-sm text-error">{{ $t.install.notApk }}</p>
            </template>
            <p v-if="releaseFailed" class="mt-2 flex flex-wrap items-center gap-3 text-error" role="alert">
              {{ $t.install.releaseError }}<button type="button" class="btn-tonal" @click="readReleases">{{ $t.install.retry }}</button>
            </p>
          </div>

          <div
            v-if="doneAs" class="mb-4 rounded-2xl p-4" data-testid="done"
            :class="missingSwitches.length ? 'bg-primary-container text-on-primary-container' : 'bg-success-container text-on-success-container'"
          >
            <p class="flex items-center gap-2 text-lg font-semibold"><AppIcon :name="missingSwitches.length ? 'touch_app' : 'check_circle'" />{{ doneTitle }}</p>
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
          <p v-if="!locked && !connecting && !toAdd && missing.length" class="mt-3 text-sm text-on-surface-variant" data-testid="missing">
            {{ $t.install.notReady }} {{ missing.map((it) => $t.install.missing[it]).join(", ") }}
          </p>
        </section>
      </div>

      <LayoutCard :android="loaded['android.json']?.bytes ?? null" :desktop="loaded['desktop.json']?.bytes ?? null" :disabled="locked" @change="arrange" />
      <InventoryCard v-if="!demo || inventory.length" :entries="inventory" @saved="unsaved = false" @load="loadInventory" />
      <p v-if="!demo" class="px-2 text-on-surface-variant">{{ $t.install.manyTablets }} <a class="link" href="../qr/">{{ $t.qr.title }}</a></p>
      <p class="px-2 text-on-surface-variant">{{ $t.install.bookmarks }} <a class="link" href="../websites/">{{ $t.websites.title }}</a></p>
    </div>
  </main>
  <SiteFooter />
</template>
