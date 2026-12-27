<script lang="ts">
import { defineComponent, type PropType } from "vue";
import { type IconName, icons } from "../../assets/icons";
import { OUTLINE, tileColour, tileLetter } from "../../layout/tile";

/** The picture of a tile. Apps and bookmarks look no different, as on the tablet. */
export default defineComponent({
  name: "TilePicture",
  props: {
    /** One item, or those of a folder. */
    items: { type: Array as PropType<{ item: string; label: string }[]>, default: () => [] },
    folder: Boolean,
    /** In a list, beside its name. */
    small: Boolean,
    /** One of Guppy's own tiles. */
    icon: { type: String as PropType<IconName | null>, default: null },
  },
  data: () => ({ OUTLINE }),
  computed: {
    symbol(): string | null {
      return this.icon && icons[this.icon];
    },
    parts(): { key: string; colour: string; letter: string; place: string }[] {
      return this.items.slice(0, this.folder ? 4 : 1).map(({ item, label }, at) => ({
        key: item, colour: tileColour(item), letter: tileLetter(label),
        place: this.folder ? `translate(${at % 2 ? 52.5 : 17.5} ${at > 1 ? 52.5 : 17.5}) scale(.3)` : "",
      }));
    },
  },
});
</script>

<template>
  <svg viewBox="0 0 100 100" :class="small ? 'size-9' : 'size-12'" class="shrink-0 overflow-visible" aria-hidden="true">
    <path v-if="folder || symbol" :d="OUTLINE" :class="folder ? 'fill-[#d5ddec]' : 'fill-navy'" />
    <path v-if="symbol" :d="symbol" transform="translate(25 75) scale(.052083)" fill="#fff" />
    <g v-for="it in parts" :key="it.key" :transform="it.place">
      <path :d="OUTLINE" :fill="it.colour" />
      <text x="50" y="70" text-anchor="middle" font-size="56" font-weight="500" fill="#fff">{{ it.letter }}</text>
    </g>
  </svg>
</template>
