<script lang="ts">
import { defineComponent, type PropType } from "vue";
import type { IconName } from "../../assets/icons";
import { type StepName, type StepState } from "../../installer/run";
import AppIcon from "../AppIcon.vue";

export type StepRows = Record<StepName, { state: StepState; progress: number | null }>;

const TONES: Record<StepState, string> = {
  waiting: "bg-surface-high text-on-surface-variant",
  running: "bg-primary-container text-on-primary-container",
  done: "bg-success-container text-on-success-container",
  failed: "bg-error-container text-on-error-container",
};
const TEXTS: Record<StepState, string> = { waiting: "text-on-surface-variant", running: "font-semibold", done: "text-success", failed: "font-semibold text-error" };

/** Three steps for people, and what each is made of. */
const PARTS = [
  { name: "app", steps: ["check", "install", "owner"] },
  { name: "settings", steps: ["rights", "config"] },
  { name: "finish", steps: ["finish"] },
] as const satisfies { name: string; steps: StepName[] }[];

/** The setup in three steps. The details appear with the first one that runs. */
export default defineComponent({
  name: "StepList",
  components: { AppIcon },
  props: { rows: { type: Object as PropType<StepRows>, required: true } },
  data: () => ({ tones: TONES, texts: TEXTS }),
  computed: {
    icons(): Partial<Record<StepState, IconName>> {
      return { done: "check", failed: "close" };
    },
    parts(): { name: (typeof PARTS)[number]["name"]; steps: readonly StepName[]; state: StepState }[] {
      return PARTS.map(({ name, steps }) => {
        const states = steps.map((step): StepState => this.rows[step].state);
        const state: StepState = states.includes("failed") ? "failed" : states.every((it) => it === "done") ? "done"
          : states.every((it) => it === "waiting") ? "waiting" : "running";
        return { name, steps, state };
      });
    },
    resting(): boolean {
      return this.parts.every((it) => it.state === "waiting");
    },
    /** For screen readers: only what changed, not the whole list. */
    announcement(): string {
      const name = PARTS.flatMap((it): readonly StepName[] => it.steps).find((step) => ["running", "failed"].includes(this.rows[step].state));
      return name ? `${this.$t.install.steps[name]}: ${this.$t.install.stepStates[this.rows[name].state]}` : "";
    },
  },
});
</script>

<template>
  <ol class="grid gap-1">
    <li v-for="(part, index) in parts" :key="part.name" class="flex gap-4 py-2" :data-testid="`part-${part.name}`" :data-state="part.state">
      <span class="relative grid size-9 shrink-0 place-items-center rounded-full font-semibold" :class="tones[part.state]">
        <span v-if="part.state === 'running'" class="absolute inset-0 animate-spin rounded-full border-3 border-primary border-t-transparent" aria-hidden="true" />
        <AppIcon v-if="icons[part.state]" :name="icons[part.state]!" class="size-5" />
        <span v-else aria-hidden="true">{{ index + 1 }}</span>
      </span>
      <div class="min-w-0 grow pt-1.5">
        <p class="font-semibold">{{ $t.install.parts[part.name] }}<span class="sr-only">: {{ $t.install.stepStates[part.state] }}</span></p>
        <ul v-if="!resting && part.steps.length > 1" class="mt-1 text-sm">
          <li v-for="step in part.steps" :key="step" :class="texts[rows[step].state]" :data-testid="`step-${step}`" :data-state="rows[step].state">
            {{ $t.install.steps[step] }}<span class="sr-only">: {{ $t.install.stepStates[rows[step].state] }}</span>
            <progress
              v-if="rows[step].state === 'running' && rows[step].progress !== null"
              class="my-1 block h-1 w-full appearance-none overflow-hidden rounded-full bg-surface-high [&::-moz-progress-bar]:bg-primary [&::-webkit-progress-bar]:bg-surface-high [&::-webkit-progress-value]:bg-primary"
              max="1" :value="rows[step].progress" :aria-label="$t.install.steps[step]"
            />
          </li>
        </ul>
      </div>
    </li>
  </ol>
  <p class="sr-only" aria-live="polite">{{ announcement }}</p>
</template>
