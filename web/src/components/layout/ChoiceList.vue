<script lang="ts">
import { defineComponent, type PropType } from "vue";
import { type Choice, itemKey } from "../../layout/model";
import TilePicture from "./TilePicture.vue";

/** Apps and bookmarks to tick, in one list with one look. */
export default defineComponent({
  name: "ChoiceList",
  components: { TilePicture },
  props: {
    choices: { type: Array as PropType<Choice[]>, required: true },
    /** The keys of what is ticked. */
    modelValue: { type: Array as PropType<string[]>, required: true },
    /** Why one cannot be ticked or unticked; empty if it can. */
    refusal: { type: Function as PropType<(choice: Choice) => string>, default: () => "" },
    disabled: Boolean,
  },
  emits: { "update:modelValue": (_keys: string[]) => true },
  methods: {
    itemKey,
    toggle(key: string, event: Event): void {
      const others = this.modelValue.filter((it) => it !== key);
      this.$emit("update:modelValue", (event.target as HTMLInputElement).checked ? [...others, key] : others);
    },
  },
});
</script>

<template>
  <div class="grid max-h-80 gap-x-4 overflow-y-auto sm:grid-cols-2 lg:grid-cols-3">
    <label v-for="it in choices" :key="it.item" class="flex min-h-12 min-w-0 items-center gap-3" :class="disabled || refusal(it) ? '' : 'cursor-pointer'">
      <input
        type="checkbox" class="size-5 shrink-0 accent-primary" :checked="modelValue.includes(itemKey(it.item))" :disabled="disabled || refusal(it) !== ''"
        @change="toggle(itemKey(it.item), $event)"
      >
      <TilePicture :items="[it]" small />
      <span class="min-w-0"><span class="block truncate">{{ it.label }}</span><span class="block truncate text-xs text-on-surface-variant">{{ refusal(it) || it.item }}</span></span>
    </label>
  </div>
</template>
