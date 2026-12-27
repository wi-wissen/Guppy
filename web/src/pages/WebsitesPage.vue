<script lang="ts">
import { defineComponent, markRaw } from "vue";
import AppIcon from "../components/AppIcon.vue";
import FilesCard, { type LoadedRow } from "../components/install/FilesCard.vue";
import SiteFooter from "../components/SiteFooter.vue";
import SiteHeader from "../components/SiteHeader.vue";
import type { Problem } from "../config/json";
import { checkFile, type InputFile, sortFiles } from "../config/package";
import { androidFile, type Site, sitesOf } from "../installer/websites";

const NAMES = ["desktop.json", "android.json"] as const;
type Name = (typeof NAMES)[number];

/** How the bookmarks open on a tablet: explains it and writes android.json. */
export default defineComponent({
  name: "WebsitesPage",
  components: { AppIcon, FilesCard, SiteFooter, SiteHeader },
  data: () => ({
    loaded: {} as Partial<Record<Name, InputFile>>,
    notes: [] as string[],
    sites: [] as Site[],
    kiosk: false,
  }),
  computed: {
    rows(): LoadedRow[] {
      return NAMES.flatMap((name) => {
        const file = this.loaded[name];
        return file ? [{ key: name, name: file.name, target: name, problems: checkFile(name, file.bytes) }] : [];
      });
    },
    usable(): boolean {
      return this.rows.every((it) => !it.problems.length);
    },
    result(): Uint8Array | null {
      const bytes = (name: Name) => this.loaded[name]?.bytes ?? null;
      return this.usable && this.sites.length ? androidFile(this.sites, this.kiosk, bytes("desktop.json"), bytes("android.json")) : null;
    },
    problems(): Problem[] {
      return this.result ? checkFile("android.json", this.result) : [];
    },
  },
  methods: {
    async addFiles(files: File[]): Promise<void> {
      const sorted = await sortFiles(await Promise.all(files.map(async (file) => ({ name: file.name, bytes: new Uint8Array(await file.arrayBuffer()) }))));
      const loaded = { ...this.loaded };
      for (const name of NAMES) {
        const file = sorted.config.get(name);
        if (file) loaded[name] = markRaw(file);
      }
      const unused = [...sorted.config.keys()].filter((it) => !(NAMES as readonly string[]).includes(it));
      this.notes = [...(unused.length ? [this.$t.websites.unused(unused)] : []), ...this.$t.install.sortNotes(sorted)];
      this.loaded = loaded;
      this.readFiles();
    },
    removeFile(key: string): void {
      const { [key as Name]: _removed, ...rest } = this.loaded;
      this.loaded = rest;
      this.readFiles();
    },
    /** The websites of the files, and those typed here. */
    readFiles(): void {
      if (!this.usable) return;
      const read = sitesOf(this.loaded["desktop.json"]?.bytes ?? null, this.loaded["android.json"]?.bytes ?? null);
      this.sites = read.sites;
      this.kiosk = read.kiosk;
    },
    add(): void {
      this.sites.push({ url: "https://", name: "", bookmark: false, open: "", hosts: "", kiosk: false });
    },
    save(): void {
      const url = URL.createObjectURL(new Blob([this.result! as Uint8Array<ArrayBuffer>], { type: "application/json" }));
      const link = document.createElement("a");
      link.href = url;
      link.download = "android.json";
      link.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    },
  },
});
</script>

<template>
  <div class="on-navy bg-navy text-light">
    <SiteHeader page="websites" />
  </div>

  <main id="main">
    <div class="on-navy bg-navy text-light">
      <div class="wrap-page pt-4 pb-10">
        <h1 class="mb-2 text-4xl font-extrabold sm:text-5xl">{{ $t.websites.title }}</h1>
        <p class="max-w-3xl text-lg text-mist">{{ $t.websites.lead }}</p>
      </div>
    </div>

    <div class="wrap-page mt-6 grid grid-cols-1 gap-4">
      <div class="grid grid-cols-1 items-start gap-4 lg:grid-cols-2">
        <section v-for="list in [$t.websites.works, $t.websites.not]" :key="list.title" class="card">
          <h2 class="mb-3 text-xl">{{ list.title }}</h2>
          <p class="mb-3 text-on-surface-variant">{{ list.text }}</p>
          <ul class="grid list-disc gap-1 pl-5">
            <li v-for="item in list.items" :key="item">{{ item }}</li>
          </ul>
        </section>
      </div>

      <FilesCard :rows="rows" :notes="notes" :disabled="false" @add="addFiles" @remove="removeFile" />

      <section class="card" aria-labelledby="sites-title">
        <h2 id="sites-title" class="mb-1 text-xl">{{ $t.websites.sites }}</h2>
        <p class="mb-4 text-on-surface-variant">{{ $t.websites.sitesHint }}</p>
        <ul class="grid gap-4">
          <li v-for="(site, index) in sites" :key="index" class="grid gap-3 border-t border-outline-variant pt-4 md:grid-cols-2" data-testid="site">
            <template v-if="site.bookmark">
              <p class="font-semibold">{{ site.name }}<br><span class="font-normal break-all text-on-surface-variant">{{ site.url }}</span></p>
            </template>
            <div v-else class="grid gap-3">
              <label class="block"><span class="mb-1 block text-sm font-semibold">{{ $t.websites.address }}</span><input v-model="site.url" class="field" type="url" autocomplete="off" spellcheck="false"></label>
              <label class="block"><span class="mb-1 block text-sm font-semibold">{{ $t.websites.name }}</span><input v-model="site.name" class="field" type="text" autocomplete="off" maxlength="60"></label>
            </div>
            <div class="grid gap-3">
              <label class="block"><span class="mb-1 block text-sm font-semibold">{{ $t.websites.opens }}</span>
                <select v-model="site.open" class="field">
                  <option value="">{{ $t.websites.usual }}</option>
                  <option value="window">{{ $t.websites.window }}</option>
                  <option value="browser">{{ $t.websites.browser }}</option>
                </select>
              </label>
              <template v-if="site.open !== 'browser'">
                <label class="block"><span class="mb-1 block text-sm font-semibold">{{ $t.websites.hosts }}</span><input v-model="site.hosts" class="field" type="text" autocomplete="off" autocapitalize="none" spellcheck="false" placeholder="login.example.org, video.example.org"></label>
              </template>
              <label class="flex min-h-12 cursor-pointer items-center gap-3"><input v-model="site.kiosk" type="checkbox" class="size-5 accent-primary">{{ $t.websites.inKiosk }}</label>
              <p v-if="site.kiosk && site.open === 'browser'" class="text-sm text-on-surface-variant" data-testid="kiosk-window">{{ $t.websites.kioskWindow }}</p>
              <button v-if="!site.bookmark" type="button" class="btn-outlined justify-self-start" @click="sites.splice(index, 1)">{{ $t.websites.remove }}</button>
            </div>
          </li>
        </ul>
        <button type="button" class="btn-tonal mt-4" data-testid="add" @click="add">{{ $t.websites.add }}</button>
        <label class="mt-5 flex min-h-12 cursor-pointer items-start gap-3 border-t border-outline-variant pt-5"><input v-model="kiosk" type="checkbox" class="mt-0.5 size-5 shrink-0 accent-primary" data-testid="kiosk">{{ $t.websites.kiosk }}</label>
        <div v-if="problems.length" class="mt-4 grid gap-2" role="alert">
          <p v-for="it in problems" :key="it.en" class="flex items-start gap-2"><AppIcon name="warning" class="size-5" />{{ it[$lang] }}</p>
        </div>
        <button type="button" class="btn-filled mt-4" :disabled="!result || problems.length > 0" data-testid="save" @click="save"><AppIcon name="download" />{{ $t.websites.save }}</button>
        <p class="mt-2 text-sm text-on-surface-variant">{{ $t.websites.saveHint }}</p>
      </section>
    </div>
  </main>
  <SiteFooter />
</template>
