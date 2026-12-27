<script lang="ts">
import { defineAsyncComponent, defineComponent, type PropType } from "vue";
import AppIcon from "../AppIcon.vue";

/** The editor on the pages that set up tablets: folded away, because most tablets of a school get the same files. */
export default defineComponent({
  name: "LayoutCard",
  components: { AppIcon, StartScreenEditor: defineAsyncComponent(() => import("./StartScreenEditor.vue")) },
  props: {
    android: { type: Object as PropType<Uint8Array | null>, default: null },
    desktop: { type: Object as PropType<Uint8Array | null>, default: null },
    disabled: Boolean,
  },
  emits: { change: (_android: Uint8Array) => true },
  data: () => ({ open: false }),
});
</script>

<template>
  <StartScreenEditor v-if="open" :android="android" :desktop="desktop" :disabled="disabled" @change="$emit('change', $event)" />
  <section v-else class="card flex flex-wrap items-center gap-4">
    <AppIcon name="home" class="text-primary" />
    <div class="grow basis-60"><h2 class="text-xl">{{ $t.layout.title }}</h2><p class="text-sm text-on-surface-variant">{{ $t.layout.cardText }}</p></div>
    <button type="button" class="btn-tonal" :disabled="disabled" data-testid="open-layout" @click="open = true">{{ $t.layout.arrange }}</button>
  </section>
</template>
