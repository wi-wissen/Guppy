<script lang="ts">
import { defineComponent } from "vue";

/** A text field with its label and an optional hint. A click on the hint's text never lands in the field. */
export default defineComponent({
  name: "TextField",
  props: {
    id: { type: String, required: true },
    label: { type: String, required: true },
    modelValue: { type: String, required: true },
    type: { type: String, default: "text" },
    hint: { type: String, default: "" },
    placeholder: { type: String, default: "" },
    wrong: Boolean,
    disabled: Boolean,
  },
  emits: { "update:modelValue": (value: string) => value !== null },
  watch: { modelValue: "show" },
  mounted() {
    this.show();
  },
  methods: {
    /** Not with ":value": Vue would write it into the page's HTML too, and a page can be saved. */
    show(): void {
      const input = this.$refs.input as HTMLInputElement;
      if (input.value !== this.modelValue) input.value = this.modelValue;
    },
    typed(event: Event): void {
      this.$emit("update:modelValue", (event.target as HTMLInputElement).value);
    },
  },
});
</script>

<template>
  <div class="min-w-0">
    <label :for="id" class="mb-1 block text-sm font-semibold">{{ label }}</label>
    <input
      :id="id" ref="input" class="field" :type="type" :placeholder="placeholder" :disabled="disabled" :aria-invalid="wrong"
      :aria-describedby="hint ? `${id}-hint` : undefined" :autocomplete="type === 'password' ? 'new-password' : 'off'" autocapitalize="none" spellcheck="false" @input="typed"
    >
    <p v-if="hint" :id="`${id}-hint`" class="mt-1 text-sm" :class="wrong ? 'text-error' : 'text-on-surface-variant'">{{ hint }}</p>
  </div>
</template>
