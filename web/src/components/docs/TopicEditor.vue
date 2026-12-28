<script lang="ts">
import { defineComponent, markRaw, type PropType } from "vue";
import type { Problem } from "../../config/json";
import { checkFile, checkPackage, type InputFile, sortFiles } from "../../config/package";
import { isReadable, type Topic, TOPIC_FILES } from "../../config/topics";
import { writeZip } from "../../config/zip";
import AppIcon from "../AppIcon.vue";
import FilesCard, { type LoadedRow } from "../install/FilesCard.vue";
import AppsForm from "../setup/AppsForm.vue";
import DesktopForm from "../setup/DesktopForm.vue";
import DrivesForm from "../setup/DrivesForm.vue";
import KeyForm from "../setup/KeyForm.vue";

/** The form of one topic on its page, for a school that wants only this file. */
export default defineComponent({
  name: "TopicEditor",
  components: { AppIcon, AppsForm, DesktopForm, DrivesForm, FilesCard, KeyForm },
  props: { topic: { type: String as PropType<Topic>, required: true } },
  data: () => ({ file: null as InputFile | null, picture: null as InputFile | null, fresh: false, notes: [] as string[] }),
  computed: {
    name(): (typeof TOPIC_FILES)[Topic] {
      return TOPIC_FILES[this.topic];
    },
    bytes(): Uint8Array | null {
      return this.file?.bytes ?? null;
    },
    problems(): Problem[] {
      if (!this.bytes) return [];
      // The picture of desktop.json has to lie next to it.
      return this.name === "desktop.json" ? checkPackage(new Map([[this.name, this.bytes]]), this.picture?.bytes ?? null).filter((it) => it.file === this.name)
        : checkFile(this.name, this.bytes);
    },
    rows(): LoadedRow[] {
      return this.file && !this.readable ? [{ key: this.name, name: this.file.name, target: this.name, problems: this.problems }] : [];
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
    clear(): void {
      this.file = this.picture = null;
    },
    /** The file alone, or a ZIP if a picture belongs to it. */
    save(): void {
      if (!this.bytes) return;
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
      <template v-if="readable">
        <h3 class="sr-only">{{ $t.topics.names[topic] }}</h3>
        <AppsForm v-if="topic === 'apps'" :bytes="bytes" @change="change" />
        <DesktopForm v-else-if="topic === 'desktop'" :bytes="bytes" :picture="picture?.name ?? ''" @change="change" @picture="choosePicture" />
        <DrivesForm v-else-if="topic === 'netdrives'" :bytes="bytes" @change="change" />
        <KeyForm v-else-if="topic === 'classroom' || topic === 'server'" :topic="topic" :bytes="bytes" :fresh="fresh" @change="change" @made="fresh = true" />
      </template>
      <button type="button" class="btn-filled mt-6" :disabled="!bytes || problems.length > 0" data-testid="save-file" @click="save"><AppIcon name="download" />{{ $t.docs.save(name) }}</button>
    </div>
  </div>
</template>
