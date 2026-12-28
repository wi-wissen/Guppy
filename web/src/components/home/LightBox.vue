<script lang="ts">
import { defineComponent, type PropType } from "vue";
import type { HomePicture } from "../../home/names";
import AppIcon from "../AppIcon.vue";
import ScreenShot from "./ScreenShot.vue";

/** One screenshot as large as the window, and the way to its neighbours. The browser keeps the focus inside and gives it back. */
export default defineComponent({
  name: "LightBox",
  components: { AppIcon, ScreenShot },
  props: { names: { type: Array as PropType<readonly HomePicture[]>, required: true } },
  data: () => ({ name: null as HomePicture | null }),
  methods: {
    open(name: HomePicture): void {
      this.name = name;
      (this.$refs.dialog as HTMLDialogElement).showModal();
    },
    close(): void {
      (this.$refs.dialog as HTMLDialogElement).close();
    },
    move(by: number): void {
      if (this.name) this.name = this.names.at((this.names.indexOf(this.name) + by) % this.names.length)!;
    },
  },
});
</script>

<template>
  <dialog
    ref="dialog" class="on-navy m-auto w-[min(80rem,100vw-1rem,(100dvh-9rem)*1.6)] max-w-none bg-transparent text-light backdrop:bg-navy" :aria-label="$t.home.large" data-testid="lightbox"
    @click.self="close" @keydown.left="move(-1)" @keydown.right="move(1)" @close="name = null"
  >
    <template v-if="name">
      <ScreenShot :key="name" :name="name" :alt="$t.home.pictures[name].alt" sizes="80rem" now class="block overflow-hidden rounded-xl" />
      <div class="mt-3 flex items-center gap-2">
        <button type="button" class="btn px-3 hover:bg-white/10" :aria-label="$t.home.previous" @click="move(-1)"><AppIcon name="arrow_back" /></button>
        <p class="grow text-center" aria-live="polite">{{ $t.home.pictures[name].caption }}</p>
        <button type="button" class="btn px-3 hover:bg-white/10" :aria-label="$t.home.following" @click="move(1)"><AppIcon name="arrow_forward" /></button>
        <button type="button" class="btn px-3 hover:bg-white/10" :aria-label="$t.home.close" autofocus @click="close"><AppIcon name="close" /></button>
      </div>
    </template>
  </dialog>
</template>
