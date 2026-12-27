<script lang="ts">
import { defineComponent, type PropType } from "vue";
import { type Entry, isAddress, isFolder, keyOf } from "../../layout/model";
import AppIcon from "../AppIcon.vue";

/** One app, bookmark or folder. Letters stand for the icons, which only the tablet has. */
export default defineComponent({
  name: "ItemTile",
  components: { AppIcon },
  props: {
    entry: { type: [String, Object] as PropType<Entry>, required: true },
    /** The names by key. */
    labels: { type: Object as PropType<ReadonlyMap<string, string>>, required: true },
    selected: Boolean,
    dark: Boolean,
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
    address(): boolean {
      return !isFolder(this.entry) && isAddress(this.entry);
    },
    label(): string {
      return isFolder(this.entry) ? this.entry.folder : this.nameOf(this.entry);
    },
    spoken(): string {
      const t = this.$t.layout;
      return this.folderItems ? t.folderOf(this.label, this.folderItems.length) : this.address ? t.bookmarkOf(this.label) : this.label;
    },
  },
  methods: {
    nameOf(item: string): string {
      return this.labels.get(keyOf(item)) ?? item;
    },
    letters: (name: string): string => [...name].slice(0, 2).join(""),
  },
});
</script>

<template>
  <button
    type="button" class="relative flex w-full min-w-0 cursor-grab touch-none flex-col items-center gap-1 rounded-2xl p-1.5 text-center select-none"
    :class="[selected ? (dark ? 'bg-white/20 ring-2 ring-amber' : 'bg-primary-container text-on-primary-container ring-2 ring-primary') : dark ? 'hover:bg-white/10' : 'hover:bg-surface-high', { 'opacity-40': dragged }]"
    :aria-label="spoken" :aria-pressed="selected" :title="label" :data-key="key"
  >
    <span v-if="mark === 'before' || mark === 'after'" class="absolute inset-y-1 w-1 rounded-full bg-brand" :class="mark === 'before' ? '-left-1' : '-right-1'" />
    <span
      class="relative grid size-11 place-items-center rounded-2xl text-lg font-bold" aria-hidden="true"
      :class="[folderItems ? 'grid-cols-2 gap-0.5 bg-mist p-1.5' : address ? 'bg-light text-navy' : 'bg-brand text-on-brand', { 'outline-3 outline-brand': mark === 'into' }]"
    >
      <template v-if="folderItems">
        <span v-for="item in folderItems.slice(0, 4)" :key="item" class="size-3.5 rounded-sm" :class="item.includes('://') ? 'bg-light' : 'bg-brand'" />
      </template>
      <template v-else>
        <!-- A picture, not a text: it would not fit the name that is read out. -->
        <span class="before:content-[attr(data-letters)]" :data-letters="letters(label)" />
        <AppIcon v-if="address" name="bookmark" class="absolute -right-2 -bottom-2 size-5" :class="dark ? 'text-amber' : 'text-primary'" />
      </template>
    </span>
    <span class="line-clamp-2 w-full text-xs leading-tight wrap-anywhere hyphens-auto">{{ label }}</span>
  </button>
</template>
