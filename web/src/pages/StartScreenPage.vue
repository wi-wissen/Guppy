<script lang="ts">
import { defineComponent, markRaw } from "vue";
import AppIcon from "../components/AppIcon.vue";
import FilesCard, { type LoadedRow } from "../components/install/FilesCard.vue";
import StartScreenEditor from "../components/layout/StartScreenEditor.vue";
import SiteFooter from "../components/SiteFooter.vue";
import SiteHeader from "../components/SiteHeader.vue";
import { demoTablets } from "../installer/demo";
import type { TabletConnector } from "../tablet/tablet";
import { checkFile, checkPackage, type InputFile, sortFiles } from "../config/package";

type Used = "android.json" | "desktop.json";
const USED: readonly string[] = ["android.json", "desktop.json"] satisfies Used[];

export default defineComponent({
  name: "StartScreenPage",
  components: { AppIcon, FilesCard, SiteFooter, SiteHeader, StartScreenEditor },
  data: () => ({
    /** They live only in this page's memory. */
    loaded: {} as Partial<Record<Used, InputFile>>,
    notes: [] as string[],
    unsaved: false,
    usb: null as TabletConnector | null,
  }),
  computed: {
    demo: () => new URLSearchParams(location.search).has("demo"),
    connector(): (() => Promise<TabletConnector>) | null {
      return this.demo || ("usb" in navigator && window.isSecureContext) ? this.connect : null;
    },
    rows(): LoadedRow[] {
      const files = new Map(Object.entries(this.loaded).map(([key, file]) => [key as Used, file.bytes]));
      // Only what both files say together: the others are not here, nor is the picture.
      const together = checkPackage(files, null).filter((it) => it.file === "android.json" && it.code !== "needs_server");
      return Object.entries(this.loaded).map(([key, file]) => ({
        key, name: file.name, target: key as Used, problems: key === "android.json" ? together : checkFile(key as Used, file.bytes),
      }));
    },
    ready(): boolean {
      return this.loaded["android.json"] !== undefined && !this.rows.some((it) => it.key === "android.json" && it.problems.length);
    },
  },
  mounted() {
    window.addEventListener("beforeunload", this.beforeUnload);
  },
  beforeUnmount() {
    window.removeEventListener("beforeunload", this.beforeUnload);
  },
  methods: {
    async connect(): Promise<TabletConnector> {
      this.usb ??= markRaw(this.demo ? demoTablets() : new (await import("../tablet/webusb")).WebUsbConnector(navigator.usb));
      return this.usb;
    },
    beforeUnload(event: BeforeUnloadEvent): void {
      if (this.unsaved) event.preventDefault();
    },
    async addFiles(files: File[]): Promise<void> {
      const sorted = await sortFiles(await Promise.all(files.map(async (file) => ({
        name: file.name, bytes: new Uint8Array(await file.arrayBuffer()),
      }))));
      const others: string[] = [];
      for (const [name, file] of sorted.config) {
        if (USED.includes(name)) this.loaded = { ...this.loaded, [name]: markRaw(file) };
        else others.push(name);
      }
      if (sorted.config.has("android.json")) this.unsaved = false;
      this.notes = [...(others.length ? [this.$t.layout.otherFiles(others)] : []), ...this.$t.install.sortNotes(sorted)];
    },
    removeFile(key: string): void {
      const { [key as Used]: _removed, ...rest } = this.loaded;
      this.loaded = rest;
      if (key === "android.json") this.unsaved = false;
    },
    changed(bytes: Uint8Array): void {
      this.loaded = { ...this.loaded, "android.json": markRaw({ name: "android.json", bytes }) };
      this.unsaved = true;
    },
    save(): void {
      const file = this.loaded["android.json"];
      if (!file) return;
      const link = document.createElement("a");
      link.href = URL.createObjectURL(new Blob([new Uint8Array(file.bytes)], { type: "application/json" }));
      link.download = "android.json";
      link.click();
      setTimeout(() => URL.revokeObjectURL(link.href), 1000);
      this.unsaved = false;
    },
  },
});
</script>

<template>
  <div class="on-navy bg-navy text-light">
    <SiteHeader page="start-screen" />
  </div>
  <main id="main">
    <div class="on-navy bg-navy text-light">
      <div class="wrap-page pt-4 pb-10">
        <h1 class="mb-2 text-4xl font-extrabold sm:text-5xl">{{ $t.layout.pageTitle }}</h1>
        <p class="flex max-w-3xl items-start gap-2 text-lg text-mist"><AppIcon name="lock" class="mt-0.5" />{{ $t.layout.pageLead }}</p>
      </div>
    </div>
    <div class="wrap-page mt-6 grid grid-cols-1 gap-4">
      <FilesCard :rows="rows" :notes="notes" :hint="$t.layout.filesHint" @add="addFiles" @remove="removeFile" />
      <StartScreenEditor :android="loaded['android.json']?.bytes ?? null" :desktop="loaded['desktop.json']?.bytes ?? null" :connector="connector" @change="changed" />
      <section class="card flex flex-wrap items-center gap-4" :aria-label="$t.layout.save">
        <button type="button" class="btn-filled" :disabled="!ready" data-testid="save" @click="save"><AppIcon name="download" />{{ $t.layout.save }}</button>
        <p class="grow basis-60 text-on-surface-variant">{{ $t.layout.saveHint }}
          <a class="link" href="../install/">{{ $t.common.install }}</a> · <a class="link" href="../qr/">{{ $t.qr.title }}</a></p>
      </section>
    </div>
  </main>
  <SiteFooter />
</template>
