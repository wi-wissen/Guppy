<script lang="ts">
import { defineComponent, type PropType } from "vue";
import type { HomePicture } from "../../home/names";
import { sizesOf } from "../../home/pictures";

/** A screenshot in the size the page needs, light or dark like the page. Its measures are known before it loads, so nothing jumps. */
export default defineComponent({
  name: "ScreenShot",
  props: {
    name: { type: String as PropType<HomePicture>, required: true },
    alt: { type: String, required: true },
    /** How wide it is shown, for the browser's choice of a file. */
    sizes: { type: String, required: true },
    /** For the picture at the top: everything else loads only when it comes into view. */
    now: { type: Boolean, default: false },
  },
  computed: {
    files() {
      return sizesOf(this.name);
    },
  },
});
</script>

<template>
  <picture>
    <source v-if="files.dark" media="(prefers-color-scheme: dark)" :srcset="files.dark.sources.webp" :sizes="sizes">
    <img
      :srcset="files.light.sources.webp" :sizes="sizes" :src="files.light.img.src" :width="files.light.img.w" :height="files.light.img.h" :alt="alt"
      :loading="now ? 'eager' : 'lazy'" :fetchpriority="now ? 'high' : undefined" decoding="async" class="block h-auto w-full"
    >
  </picture>
</template>
