<script lang="ts">
import { defineComponent, type PropType } from "vue";
import type { IconName } from "../../assets/icons";
import { STEPS, type StepName, type StepState } from "../../installer/run";
import AppIcon from "../AppIcon.vue";

export type StepRows = Record<StepName, { state: StepState; progress: number | null }>;

const TONES: Record<StepState, string> = {
  waiting: "bg-surface-high text-on-surface-variant",
  running: "bg-primary-container text-on-primary-container",
  done: "bg-success-container text-on-success-container",
  failed: "bg-error-container text-on-error-container",
};

/** The steps of the setup, each with its result. */
export default defineComponent({
  name: "StepList",
  components: { AppIcon },
  props: { rows: { type: Object as PropType<StepRows>, required: true } },
  data: () => ({ steps: STEPS, tones: TONES }),
  computed: {
    icons(): Partial<Record<StepState, IconName>> {
      return { done: "check", failed: "close" };
    },
    /** For screen readers: only what changed, not the whole list. */
    announcement(): string {
      const name = STEPS.find((step) => ["running", "failed"].includes(this.rows[step].state));
      return name ? `${this.$t.install.steps[name][0]}: ${this.$t.install.stepStates[this.rows[name].state]}` : "";
    },
  },
});
</script>

<template>
  <ol class="grid gap-1">
    <li v-for="(step, index) in steps" :key="step" class="flex gap-4 py-2" :data-testid="`step-${step}`" :data-state="rows[step].state">
      <span class="relative grid size-9 shrink-0 place-items-center rounded-full font-semibold" :class="tones[rows[step].state]">
        <span v-if="rows[step].state === 'running'" class="absolute inset-0 animate-spin rounded-full border-3 border-primary border-t-transparent" aria-hidden="true" />
        <AppIcon v-if="icons[rows[step].state]" :name="icons[rows[step].state]!" class="size-5" />
        <span v-else aria-hidden="true">{{ index + 1 }}</span>
      </span>
      <div class="min-w-0 grow">
        <p class="font-semibold">{{ $t.install.steps[step][0] }}<span class="sr-only">: {{ $t.install.stepStates[rows[step].state] }}</span></p>
        <p class="text-sm text-on-surface-variant">{{ $t.install.steps[step][1] }}</p>
        <progress
          v-if="rows[step].state === 'running' && rows[step].progress !== null"
          class="mt-2 h-1 w-full appearance-none overflow-hidden rounded-full bg-surface-high [&::-moz-progress-bar]:bg-primary [&::-webkit-progress-bar]:bg-surface-high [&::-webkit-progress-value]:bg-primary"
          max="1" :value="rows[step].progress" :aria-label="$t.install.steps[step][0]"
        />
      </div>
    </li>
  </ol>
  <p class="sr-only" aria-live="polite">{{ announcement }}</p>
</template>
