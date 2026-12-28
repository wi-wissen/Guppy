<script lang="ts">
import { defineComponent, markRaw, type PropType } from "vue";
import type { Problem } from "../../config/json";
import { checkFile, checkPackage, type InputFile, sortFiles } from "../../config/package";
import { isReadable, readDesktop, type Topic, TOPIC_FILES } from "../../config/topics";
import { writeZip } from "../../config/zip";
import { editorExample } from "../../docs/files";
import AppIcon from "../AppIcon.vue";
import FilesCard, { type LoadedRow } from "../install/FilesCard.vue";
import TilePicture from "../layout/TilePicture.vue";
import AppsForm from "../setup/AppsForm.vue";
import DesktopForm from "../setup/DesktopForm.vue";
import DrivesForm from "../setup/DrivesForm.vue";
import KeyForm from "../setup/KeyForm.vue";

/** The form of one topic on its page: filled in with an example, and for a school that wants only this file. */
export default defineComponent({
  name: "TopicEditor",
  components: { AppIcon, AppsForm, DesktopForm, DrivesForm, FilesCard, KeyForm, TilePicture },
  props: { topic: { type: String as PropType<Topic>, required: true } },
  data: () => ({
    /** Nothing of the example gets into a file: it can neither be changed nor saved. */
    isExample: true, file: null as InputFile | null, picture: null as InputFile | null, fresh: false, notes: [] as string[],
  }),
  computed: {
    name(): (typeof TOPIC_FILES)[Topic] {
      return TOPIC_FILES[this.topic];
    },
    bytes(): Uint8Array | null {
      return this.isExample ? new TextEncoder().encode(editorExample(this.topic, this.$lang)) : this.file?.bytes ?? null;
    },
    problems(): Problem[] {
      if (!this.bytes || this.isExample) return [];
      // The picture of desktop.json has to lie next to it.
      return this.name === "desktop.json" ? checkPackage(new Map([[this.name, this.bytes]]), this.picture?.bytes ?? null).filter((it) => it.file === this.name)
        : checkFile(this.name, this.bytes);
    },
    rows(): LoadedRow[] {
      return this.file && !this.readable ? [{ key: this.name, name: this.file.name, target: this.name, problems: this.problems }] : [];
    },
    /** What the bookmarks look like on the tablet. */
    bookmarks(): Map<string, string> {
      return new Map(readDesktop(this.bytes).bookmarks.filter((it) => it.title && it.url).map((it) => [it.url, it.title]));
    },
    readable(): boolean {
      return isReadable(this.name, this.bytes);
    },
  },
  methods: {
    async load(files: File[]): Promise<void> {
      const sorted = await sortFiles(await Promise.all(files.map(async (it) => ({ name: it.name, bytes: new Uint8Array(await it.arrayBuffer()) }))));
      const file = sorted.config.get(this.name);
      if (file) {
        this.isExample = false;
        this.file = markRaw(file);
        this.fresh = false;
      }
      if (sorted.picture) this.picture = markRaw(sorted.picture);
      const unused = [...sorted.config.keys()].filter((it) => it !== this.name);
      this.notes = [...(unused.length ? [this.$t.websites.unused(unused)] : []), ...this.$t.install.sortNotes(sorted)];
    },
    change(bytes: Uint8Array | null): void {
      this.file = bytes && markRaw({ name: this.file?.name ?? this.name, bytes });
    },
    async choosePicture(file: File | null): Promise<void> {
      this.picture = file && markRaw({ name: file.name, bytes: new Uint8Array(await file.arrayBuffer()) });
    },
    async startOwn(): Promise<void> {
      this.isExample = false;
      await this.$nextTick();
      (this.$refs.form as HTMLElement).focus();
    },
    clear(): void {
      this.file = this.picture = null;
    },
    /** The file alone, or a ZIP if a picture belongs to it. */
    save(): void {
      if (!this.bytes || this.isExample) return;
      const link = document.createElement("a");
      const blob = this.picture ? new Blob([writeZip([{ name: this.name, bytes: this.bytes }, this.picture], new Date())], { type: "application/zip" })
        : new Blob([new Uint8Array(this.bytes)], { type: "application/json" });
      link.href = URL.createObjectURL(blob);
      link.download = this.picture ? this.$t.install.saveName : this.name;
      link.click();
      setTimeout(() => URL.revokeObjectURL(link.href), 10_000);
      this.fresh = false;
    },
  },
});
</script>

<template>
  <div class="grid grid-cols-1 gap-4" data-testid="editor">
    <FilesCard :line="$t.docs.open(name)" :hint="$t.docs.openText" :rows="rows" :notes="notes" @add="load" @remove="clear" />
    <div class="card">
      <ul v-if="readable && problems.length" class="mb-4 grid gap-1 rounded-2xl bg-error-container p-4 text-on-error-container" role="alert">
        <li v-for="(problem, index) in problems" :key="index">{{ $lang === "de" ? problem.de : problem.en }}</li>
      </ul>
      <div v-if="isExample" class="mb-5 flex flex-wrap items-center gap-3 rounded-2xl bg-primary-container p-4 text-on-primary-container" data-testid="example">
        <p class="grow basis-60"><strong>{{ $t.docs.example }}</strong> {{ $t.docs.exampleText }}</p>
        <button type="button" class="btn-filled" data-testid="start-own" @click="startOwn">{{ $t.docs.startOwn }}</button>
      </div>
      <h3 v-if="readable" class="sr-only">{{ $t.topics.names[topic] }}</h3>
      <div v-if="readable" :class="{ 'grid gap-6 lg:grid-cols-[1fr_13rem]': topic === 'desktop' }">
        <fieldset :key="String(isExample)" ref="form" :disabled="isExample" :aria-label="$t.topics.names[topic]" tabindex="-1" class="min-w-0 outline-none">
          <AppsForm v-if="topic === 'apps'" :bytes="bytes" @change="change" />
          <DesktopForm v-else-if="topic === 'desktop'" :bytes="bytes" :picture="picture?.name ?? ''" @change="change" @picture="choosePicture" />
          <DrivesForm v-else-if="topic === 'netdrives'" :bytes="bytes" @change="change" />
          <KeyForm v-else-if="topic === 'classroom' || topic === 'server'" :topic="topic" :bytes="bytes" :fresh="fresh" @change="change" @made="fresh = true" />
        </fieldset>
        <div v-if="topic === 'desktop'" data-testid="result">
          <h3 class="mb-3 font-semibold">{{ $t.docs.result }}</h3>
          <ul v-if="bookmarks.size" class="grid grid-cols-3 gap-3 rounded-2xl bg-surface p-4 lg:grid-cols-2">
            <li v-for="[item, label] in bookmarks" :key="item" class="grid justify-items-center gap-1 text-center text-xs leading-tight wrap-anywhere"><TilePicture :items="[{ item, label }]" :folder="false" />{{ label }}</li>
          </ul>
          <p v-else class="text-sm text-on-surface-variant">{{ $t.docs.noResult }}</p>
        </div>
      </div>
      <button v-if="!isExample" type="button" class="btn-filled mt-6" :disabled="!bytes || problems.length > 0" data-testid="save-file" @click="save"><AppIcon name="download" />{{ $t.docs.save(name) }}</button>
    </div>
  </div>
</template>
