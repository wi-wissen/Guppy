<script lang="ts">
import { defineComponent } from "vue";

/** A tick with a name and a line about it. */
export default defineComponent({
  name: "TickBox",
  props: {
    modelValue: Boolean,
    label: { type: String, required: true },
    text: { type: String, default: "" },
    disabled: Boolean,
  },
  emits: { "update:modelValue": (value: boolean) => typeof value === "boolean" },
  methods: {
    ticked(event: Event): void {
      this.$emit("update:modelValue", (event.target as HTMLInputElement).checked);
    },
  },
});
</script>

<template>
  <label class="flex min-h-12 cursor-pointer items-center gap-3 rounded-xl px-2 py-1 hover:bg-surface-high has-disabled:cursor-default">
    <input type="checkbox" class="size-5 shrink-0 accent-primary" :checked="modelValue" :disabled="disabled" @change="ticked">
    <span><span class="font-semibold">{{ label }}</span><span v-if="text" class="block text-sm text-on-surface-variant">{{ text }}</span></span>
  </label>
</template>
