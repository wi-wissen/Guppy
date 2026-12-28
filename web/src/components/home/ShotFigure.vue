<script lang="ts">
import { defineComponent, type PropType } from "vue";
import type { HomePicture } from "../../home/names";
import ScreenShot from "./ScreenShot.vue";

/** A screenshot with its caption. A click shows it large. */
export default defineComponent({
  name: "ShotFigure",
  components: { ScreenShot },
  props: {
    name: { type: String as PropType<HomePicture>, required: true },
    sizes: { type: String, required: true },
  },
  emits: { open: (name: HomePicture) => Boolean(name) },
});
</script>

<template>
  <figure>
    <button type="button" class="relative block w-full cursor-zoom-in overflow-hidden rounded-2xl border border-outline-variant" aria-haspopup="dialog" :data-shot="name" @click="$emit('open', name)">
      <span class="sr-only">{{ $t.home.enlarge }}</span>
      <ScreenShot :name="name" :alt="$t.home.pictures[name].alt" :sizes="sizes" />
    </button>
    <figcaption class="mt-2 px-1 text-on-surface-variant"><slot>{{ $t.home.pictures[name].caption }}</slot></figcaption>
  </figure>
</template>
