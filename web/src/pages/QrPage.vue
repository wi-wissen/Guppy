<script lang="ts">
import { encode } from "uqr";
import { defineComponent, markRaw } from "vue";
import AppIcon from "../components/AppIcon.vue";
import AdviceBox from "../components/install/AdviceBox.vue";
import FilesCard, { type LoadedRow } from "../components/install/FilesCard.vue";
import LayoutCard from "../components/layout/LayoutCard.vue";
import TabletsCard from "../components/install/TabletsCard.vue";
import SiteFooter from "../components/SiteFooter.vue";
import SiteHeader from "../components/SiteHeader.vue";
import type { ConfigFileName } from "../config/checks";
import type { Problem } from "../config/json";
import { checkPackage, deviceFile, identityFrom, type InputFile, isNamePart, openDrives, type Role, sortFiles, wallpaperName, wifiOf } from "../config/package";
import { type KnownTablet, MAX_TABLETS, type TabletList, tabletRuns } from "../installer/known";
import { bestQr, EASY_QR_BYTES, MAX_QR_BYTES, newSetupCode } from "../installer/qr";
import { loadReleases, type ReleaseList } from "../installer/release";

/** The path of all dark squares, for one SVG path with one unit per square. */
function squares(data: boolean[][]): string {
  return data.flatMap((row, y) => row.flatMap((dark, x) => (dark ? [`M${x} ${y}h1v1h-1z`] : []))).join("");
}

export default defineComponent({
  name: "QrPage",
  components: { AdviceBox, AppIcon, FilesCard, LayoutCard, SiteFooter, SiteHeader, TabletsCard },
  data: () => ({
    roles: ["pupil", "teacher"] as const,
    loaded: {} as Partial<Record<ConfigFileName, InputFile>>,
    notes: [] as string[],
    room: "",
    role: "pupil" as Role,
    known: null as TabletList | null,
    /** Only the tablets of this room; empty: all. */
    knownRoom: "",
    list: null as ReleaseList | null,
    releaseFailed: false,
    making: false,
    /** What the code was made from has changed since: null. */
    made: null as { path: string; size: number; bytes: number; code: string; layoutLeftOut: boolean } | null,
    tooLarge: false,
  }),
  computed: {
    /** With any number: every tablet gets its own later. */
    files(): Map<ConfigFileName, Uint8Array> {
      const files = new Map(Object.entries(this.loaded).map(([name, file]) => [name as ConfigFileName, file.bytes]));
      files.set("device.json", deviceFile({ room: isNamePart(this.room) ? this.room : "a", number: "1", role: this.role }));
      return files;
    },
    hasPicture(): boolean {
      return wallpaperName(this.files) !== null;
    },
    problems(): Problem[] {
      const problems = checkPackage(this.files, null);
      const t = { en: "", de: "" };
      return problems.map((it) => (it.file === "desktop.json" && it.code === "missing_file"
        ? { ...it, ...t, [this.$lang]: this.$t.qr.pictureLeftOut } : it));
    },
    rows(): LoadedRow[] {
      return Object.entries(this.loaded).map(([key, file]) => ({
        key, name: file.name, target: key as ConfigFileName, problems: this.problems.filter((it) => it.file === key),
      }));
    },
    openDrives(): string[] {
      const file = this.loaded["netdrives.json"];
      return file ? openDrives(file.bytes) : [];
    },
    fileNotes(): string[] {
      return [
        ...(this.rows.length && !this.loaded["admin.json"] ? [this.$t.install.adminMissing] : []),
        ...(this.rows.length && !this.loaded["network.json"] ? [this.$t.qr.noWifi] : []),
        ...(this.openDrives.length ? [this.$t.install.openDrives(this.openDrives)] : []),
        ...this.notes,
      ];
    },
    wifi(): ReturnType<typeof wifiOf> {
      const network = this.loaded["network.json"];
      return network ? wifiOf(network.bytes) : null;
    },
    tablets(): KnownTablet[] {
      return this.known?.tablets.filter((it) => !this.knownRoom || it.room === this.knownRoom) ?? [];
    },
    /** Choosing one room makes the code smaller. */
    manyRooms(): boolean {
      return new Set(this.tablets.map((it) => it.room)).size > 1;
    },
    released(): boolean {
      return this.list !== null && this.list.signer !== "" && Object.keys(this.list.releases).length > 0;
    },
    ready(): boolean {
      return this.released && !this.problems.length && isNamePart(this.room) && !this.known?.problems.length && this.tablets.length <= MAX_TABLETS;
    },
    dense(): boolean {
      return this.made !== null && this.made.bytes > EASY_QR_BYTES;
    },
    root(): URL {
      return new URL(this.$lang === "de" ? "../../" : "../", location.href);
    },
  },
  watch: {
    room: "forget",
    role: "forget",
    loaded: "forget",
    known: "forget",
    knownRoom: "forget",
  },
  async mounted() {
    try {
      this.list = await loadReleases(this.root);
    } catch {
      this.releaseFailed = true;
    }
  },
  methods: {
    setKnown(list: TabletList | null): void {
      this.known = list && markRaw(list);
      this.knownRoom = "";
    },
    forget(): void {
      this.made = null;
      this.tooLarge = false;
    },
    async addFiles(files: File[]): Promise<void> {
      const sorted = await sortFiles(await Promise.all(files.map(async (file) => ({
        name: file.name, bytes: new Uint8Array(await file.arrayBuffer()),
      }))));
      for (const [name, file] of sorted.config) {
        if (name === "device.json") {
          // Only room and role: every tablet makes its own device.json.
          const { room, role } = identityFrom(file.bytes);
          this.room = room ?? this.room;
          this.role = role ?? this.role;
        } else this.loaded = { ...this.loaded, [name]: markRaw(file) };
      }
      this.notes = this.$t.install.sortNotes(sorted);
    },
    removeFile(key: string): void {
      const { [key as ConfigFileName]: _removed, ...rest } = this.loaded;
      this.loaded = rest;
    },
    arrange(bytes: Uint8Array): void {
      this.loaded = { ...this.loaded, "android.json": markRaw({ name: this.loaded["android.json"]?.name ?? "android.json", bytes }) };
    },
    async make(): Promise<void> {
      if (!this.ready || this.making) return;
      this.making = true;
      this.forget();
      try {
        const code = newSetupCode();
        const files = new Map([...this.files].filter(([name]) => name !== "device.json"));
        const channel = this.list!.releases.stable ? "stable" : "testing";
        const { bytes, layoutLeftOut } = await bestQr(
          new URL(`apk/guppy-${channel}.apk`, this.root), this.list!.signer, this.wifi,
          { room: this.room.trim().toLowerCase(), role: this.role, files, tablets: await tabletRuns(this.tablets) }, code);
        if (bytes.length > MAX_QR_BYTES) {
          this.tooLarge = true;
          return;
        }
        // As bytes, so that umlauts stay UTF-8.
        const { data, size } = encode([...bytes], { ecc: "L", border: 4 });
        this.made = markRaw({ path: squares(data), size, bytes: bytes.length, code, layoutLeftOut });
        // The button is gone. The code is what has to be read next.
        await this.$nextTick();
        (this.$refs.code as HTMLElement).focus({ preventScroll: true });
      } finally {
        this.making = false;
      }
    },
    print: () => window.print(),
  },
});
</script>

<template>
  <div class="on-navy bg-navy text-light print:hidden">
    <SiteHeader page="qr" />
  </div>

  <main id="main">
    <div class="on-navy bg-navy text-light print:hidden">
      <div class="wrap-page pt-4 pb-10">
        <h1 class="mb-2 text-4xl font-extrabold sm:text-5xl">{{ $t.qr.title }}</h1>
        <p class="flex max-w-3xl items-start gap-2 text-lg text-mist"><AppIcon name="lock" class="mt-0.5" />{{ $t.qr.lead }}</p>
      </div>
    </div>

    <div class="wrap-page mt-6 grid grid-cols-1 gap-4">
      <div class="grid gap-2 rounded-3xl bg-primary-container p-5 text-on-primary-container print:hidden">
        <p v-for="text in [$t.qr.limits, $t.qr.playProtect]" :key="text" class="flex items-start gap-3"><AppIcon name="info" />{{ text }}</p>
        <p v-if="list && !released" class="flex items-start gap-3 font-semibold" data-testid="no-release"><AppIcon name="warning" />{{ $t.qr.noRelease }}</p>
        <p v-if="releaseFailed" class="flex items-start gap-3 font-semibold" role="alert"><AppIcon name="warning" />{{ $t.install.releaseError }}</p>
      </div>

      <div class="grid grid-cols-1 items-start gap-4 lg:grid-cols-2">
        <div class="grid grid-cols-1 gap-4 print:hidden">
          <FilesCard :rows="rows" :notes="fileNotes" :disabled="making" @add="addFiles" @remove="removeFile" />
          <section class="card" aria-labelledby="room-title">
            <h2 id="room-title" class="mb-4 text-xl">{{ $t.qr.room }}</h2>
            <label for="room" class="mb-1 block text-sm font-semibold">{{ $t.install.room }}</label>
            <input
              id="room" v-model="room" class="field" type="text" autocomplete="off" autocapitalize="none" spellcheck="false" maxlength="60" placeholder="r204"
              :aria-invalid="room !== '' && !/^[a-z0-9]+$/i.test(room.trim())" aria-describedby="room-rule"
            >
            <p id="room-rule" class="mt-1 mb-4 text-sm text-on-surface-variant">{{ $t.install.nameRule }}</p>
            <fieldset>
              <legend class="mb-1 text-sm font-semibold">{{ $t.install.role }}</legend>
              <label v-for="it in roles" :key="it" class="flex min-h-12 cursor-pointer items-center gap-3">
                <input v-model="role" type="radio" name="role" :value="it" class="size-5 accent-primary">
                <span><strong>{{ $t.install[it] }}</strong> <span class="text-sm text-on-surface-variant">{{ it === "pupil" ? $t.install.pupilHint : $t.install.teacherHint }}</span></span>
              </label>
            </fieldset>
          </section>
          <TabletsCard :list="known" :room="knownRoom" :disabled="making" @list="setKnown" @room="knownRoom = $event" />
        </div>

        <section class="card print:p-0" :aria-label="$t.qr.make">
          <template v-if="made">
            <!-- Always dark on white: cameras need it, also in dark mode. -->
            <svg :viewBox="`0 0 ${made.size} ${made.size}`" class="w-full rounded-2xl bg-white" role="img" :aria-label="$t.qr.alt" shape-rendering="crispEdges" data-testid="qr">
              <path :d="made.path" fill="#000" />
            </svg>
            <div class="print:hidden">
              <p v-if="made.layoutLeftOut" class="mt-3 flex items-start gap-2 rounded-2xl bg-primary-container p-3 text-sm text-on-primary-container" data-testid="layout-left-out"><AppIcon name="warning" class="size-5" />{{ loaded["server.json"] ? $t.layout.qrFromServer : $t.layout.qrLeftOut }}</p>
              <p v-if="dense" class="mt-3 flex items-start gap-2 text-sm"><AppIcon name="info" class="size-5" />{{ $t.qr.dense }} {{ manyRooms ? $t.qr.oneRoom : "" }}</p>
              <div ref="code" tabindex="-1" class="mt-5">
                <p class="text-sm font-semibold">{{ $t.qr.code }}</p>
                <p class="font-mono text-4xl font-bold tracking-wider" data-testid="code">{{ made.code }}</p>
              </div>
              <p class="mt-1 text-on-surface-variant">{{ $t.qr.codeHint }}</p>
              <p v-if="wifi" class="mt-4 flex items-start gap-2 text-sm"><AppIcon name="wifi" class="size-5" />{{ $t.qr.readable(wifi.ssid) }}</p>
              <button type="button" class="btn-tonal mt-5" @click="print">{{ $t.qr.print }}</button>
            </div>
          </template>
          <template v-else>
            <AdviceBox v-if="tooLarge" class="mb-4" :advice="[tablets.length ? $t.qr.tooLargeList : $t.qr.tooLarge, manyRooms ? $t.qr.oneRoom : '']" data-testid="too-large" />
            <button type="button" class="btn-filled" :disabled="!ready || making" data-testid="make" @click="make">{{ making ? $t.qr.making : $t.qr.make }}</button>
            <p v-if="!ready && released" class="mt-3 text-sm text-on-surface-variant">{{ $t.qr.missing }}</p>
          </template>
          <div class="mt-6 border-t border-outline-variant pt-5 print:hidden">
            <h2 class="mb-3 text-xl">{{ $t.qr.howTitle }}</h2>
            <ol class="grid gap-2">
              <li v-for="(step, index) in $t.qr.how" :key="step" class="flex gap-3">
                <span class="grid size-7 shrink-0 place-items-center rounded-full bg-surface-high text-sm font-semibold" aria-hidden="true">{{ index + 1 }}</span>{{ step }}
              </li>
            </ol>
          </div>
        </section>
      </div>
      <LayoutCard class="print:hidden" :android="loaded['android.json']?.bytes ?? null" :desktop="loaded['desktop.json']?.bytes ?? null" :disabled="making" @change="arrange" />
    </div>
  </main>
  <SiteFooter class="print:hidden" />
</template>
