<script lang="ts">
import { defineComponent, type PropType } from "vue";
import { type IconName, icons } from "../assets/icons";

export default defineComponent({
  name: "AppIcon",
  props: { name: { type: String as PropType<IconName>, required: true } },
  computed: {
    path(): string {
      return icons[this.name];
    },
  },
});
</script>

<template>
  <svg viewBox="0 -960 960 960" fill="currentColor" aria-hidden="true" class="size-6 shrink-0"><path :d="path" /></svg>
</template>
