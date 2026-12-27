<script lang="ts">
import { defineComponent, type PropType } from "vue";
import { type Entry, isAddress, isFolder, keyOf } from "../../layout/model";
import TilePicture from "./TilePicture.vue";

/** One app, bookmark or folder. */
export default defineComponent({
  name: "ItemTile",
  components: { TilePicture },
  props: {
    entry: { type: [String, Object] as PropType<Entry>, required: true },
    /** The names by key. */
    labels: { type: Object as PropType<ReadonlyMap<string, string>>, required: true },
    selected: Boolean,
    /** On the picture of the tablet, which is light in the dark mode as well. */
    preview: Boolean,
    /** The dock has no names, as on the tablet. */
    nameless: Boolean,
    dragged: Boolean,
    /** Where a dragged tile would go. */
    mark: { type: String as PropType<"before" | "after" | "into" | null>, default: null },
  },
  computed: {
    key(): string {
      return keyOf(this.entry);
    },
    folderItems(): string[] | null {
      return isFolder(this.entry) ? this.entry.items : null;
    },
    parts(): { item: string; label: string }[] {
      return (isFolder(this.entry) ? this.entry.items : [this.entry]).map((item) => ({ item, label: this.nameOf(item) }));
    },
    label(): string {
      return isFolder(this.entry) ? this.entry.folder : this.nameOf(this.entry);
    },
    /** Only for screen readers: apps and bookmarks look alike. */
    kind(): string {
      const t = this.$t.layout;
      return this.folderItems ? t.folderWith(this.folderItems.length) : isAddress(this.entry as string) ? t.bookmark : t.app;
    },
  },
  methods: {
    nameOf(item: string): string {
      return this.labels.get(keyOf(item)) ?? item;
    },
  },
});
</script>

<template>
  <button
    type="button" class="relative flex w-full min-w-0 cursor-grab touch-none flex-col items-center gap-1 rounded-2xl px-0.5 py-1.5 text-center sm:px-1.5 select-none"
    :class="[selected ? (preview ? 'bg-white ring-2 ring-navy' : 'bg-primary-container text-on-primary-container ring-2 ring-primary') : preview ? 'hover:bg-white/60' : 'hover:bg-surface-high', { 'opacity-40': dragged }]"
    :aria-pressed="selected" :title="nameless ? label : undefined" :data-key="key"
  >
    <span v-if="mark === 'before' || mark === 'after'" class="absolute inset-y-1 w-1 rounded-full bg-brand" :class="mark === 'before' ? '-left-1' : '-right-1'" />
    <TilePicture class="max-w-full" :items="parts" :folder="folderItems !== null" :class="{ 'scale-115': mark === 'into' }" />
    <span :class="nameless ? 'sr-only' : 'line-clamp-2 w-full text-xs leading-tight wrap-anywhere hyphens-auto'">{{ label }}<span class="sr-only">{{ kind }}</span></span>
  </button>
</template>
