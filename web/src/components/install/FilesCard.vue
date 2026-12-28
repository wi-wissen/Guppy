<script lang="ts">
import { defineComponent, type PropType } from "vue";
import type { IconName } from "../../assets/icons";
import type { ConfigFileName } from "../../config/checks";
import type { Problem } from "../../config/json";
import AppIcon from "../AppIcon.vue";

export interface LoadedRow {
  key: string;
  name: string;
  /** Null: a picture. */
  target: ConfigFileName | null;
  problems: Problem[];
}

const ICONS: Record<ConfigFileName, IconName> = {
  "device.json": "badge", "admin.json": "key", "network.json": "wifi", "classroom.json": "school",
  "netdrives.json": "folder_shared", "desktop.json": "bookmark", "server.json": "dns", "android.json": "apps",
};

/** Loads the configuration files and shows what is wrong with them. */
export default defineComponent({
  name: "FilesCard",
  components: { AppIcon },
  props: {
    rows: { type: Array as PropType<LoadedRow[]>, required: true },
    notes: { type: Array as PropType<string[]>, required: true },
    disabled: Boolean,
    /** Which files this page takes, if not all. */
    hint: { type: String, default: "" },
    /** One line instead of a card with a field to drop files on. Files can be dropped on it all the same. */
    line: { type: String, default: "" },
  },
  emits: { add: (files: File[]) => files.length > 0, remove: (key: string) => key.length > 0 },
  data: () => ({ dragging: false, listed: false }),
  computed: {
    wrong(): boolean {
      return this.rows.some((it) => it.problems.length > 0);
    },
    /** For screen readers: what became of the files. */
    summary(): string {
      const t = this.$t.install;
      return this.rows.map((it) => `${it.name}: ${it.problems.length ? t.fileProblems(it.problems.length) : t.fileOk}`).join(". ");
    },
  },
  methods: {
    icon: (row: LoadedRow): IconName => (row.target ? ICONS[row.target] : "image"),
    choose(): void {
      (this.$refs.input as HTMLInputElement).click();
    },
    /** The button goes away with its row. */
    remove(key: string): void {
      this.$emit("remove", key);
      (this.$refs.choose as HTMLButtonElement).focus({ preventScroll: true });
    },
    chosen(event: Event): void {
      const input = event.target as HTMLInputElement;
      const files = [...(input.files ?? [])];
      // Empty again, so that the same corrected file can be chosen once more.
      input.value = "";
      if (files.length) this.$emit("add", files);
    },
    dropped(event: DragEvent): void {
      this.dragging = false;
      const files = [...(event.dataTransfer?.files ?? [])];
      if (files.length && !this.disabled) this.$emit("add", files);
    },
  },
});
</script>

<template>
  <section class="card" aria-labelledby="files-title">
    <h2 v-if="!line" id="files-title" class="mb-4 text-xl">{{ $t.install.files }}</h2>
    <div
      v-if="line" class="-m-2 flex flex-wrap items-center gap-x-4 gap-y-3 rounded-2xl p-2" :class="{ 'bg-primary-container text-on-primary-container': dragging }"
      @dragover.prevent="dragging = true" @dragleave="dragging = false" @drop.prevent="dropped"
    >
      <div class="grow basis-60"><h2 id="files-title" class="text-lg">{{ line }}</h2><p class="text-sm" :class="{ 'text-on-surface-variant': !dragging }">{{ hint }}</p></div>
      <button ref="choose" type="button" class="btn-tonal" :disabled="disabled" @click="choose"><AppIcon name="upload_file" />{{ $t.install.load }}</button>
    </div>
    <div
      v-else
      class="rounded-2xl border-2 border-dashed p-5 text-center"
      :class="dragging ? 'border-primary bg-primary-container text-on-primary-container' : 'border-outline-variant'"
      @dragover.prevent="dragging = true" @dragleave="dragging = false" @drop.prevent="dropped"
    >
      <p class="flex flex-wrap items-center justify-center gap-x-3 gap-y-2">
        <span class="max-sm:hidden">{{ $t.install.filesDrop }}</span>
        <button ref="choose" type="button" class="btn-tonal" :disabled="disabled" @click="choose"><AppIcon name="upload_file" />{{ $t.install.filesChoose }}</button>
      </p>
      <p class="mt-3 text-sm text-on-surface-variant">{{ hint || $t.install.filesHint }}</p>
    </div>
    <input ref="input" type="file" multiple hidden accept=".json,.zip,.jpg,.jpeg,.png,.txt" data-testid="files" @change="chosen">

    <p class="sr-only" role="status" data-testid="summary">{{ summary }}</p>
    <button
      v-if="line && rows.length && !wrong" type="button" class="mt-2 flex min-h-12 cursor-pointer items-center gap-2 font-semibold text-success" :aria-expanded="listed" data-testid="loaded" @click="listed = !listed"
    ><AppIcon name="check_circle" />{{ $t.install.loaded(rows.length) }}<AppIcon name="arrow_forward" class="size-5" :class="listed ? '-rotate-90' : 'rotate-90'" /></button>
    <ul v-if="rows.length && (!line || wrong || listed)" class="mt-4 grid grid-cols-1 gap-2">
      <li v-for="row in rows" :key="row.key" class="rounded-2xl bg-surface p-3" :data-testid="`file-${row.key}`">
        <div class="flex items-center gap-3">
          <AppIcon :name="icon(row)" class="text-on-surface-variant" />
          <div class="min-w-0 grow">
            <p class="truncate font-semibold">{{ row.target ? $t.install.fileNames[row.target] : $t.install.picture }}</p>
            <p class="truncate text-sm text-on-surface-variant">{{ row.name }}</p>
          </div>
          <span class="flex items-center gap-1 text-sm font-semibold" :class="row.problems.length ? 'text-error' : 'text-success'">
            <AppIcon :name="row.problems.length ? 'error' : 'check_circle'" class="size-5" />
            <span class="max-sm:sr-only">{{ row.problems.length ? $t.install.fileProblems(row.problems.length) : $t.install.fileOk }}</span>
          </span>
          <button
            type="button" class="grid size-12 shrink-0 cursor-pointer place-items-center rounded-full hover:bg-surface-high disabled:opacity-40"
            :aria-label="$t.install.remove(row.name)" :disabled="disabled" @click="remove(row.key)"
          ><AppIcon name="close" /></button>
        </div>
        <ul v-if="row.problems.length" class="mt-2 grid gap-1 pl-9 text-sm">
          <li v-for="(problem, index) in row.problems" :key="index">
            <strong v-if="problem.line">{{ $t.install.line(problem.line) }}</strong>{{ $lang === "de" ? problem.de : problem.en }}
          </li>
        </ul>
      </li>
    </ul>
    <div role="status">
      <p v-for="note in notes" :key="note" class="mt-3 flex items-start gap-2 text-sm text-on-surface-variant"><AppIcon name="info" class="size-5" />{{ note }}</p>
    </div>
  </section>
</template>
