<script lang="ts">
import { defineComponent, type PropType } from "vue";
import AppIcon from "../AppIcon.vue";

export interface ShownProblem {
  file: string;
  line: number;
  en: string;
  de: string;
}

/** What went wrong and what to do about it. */
export default defineComponent({
  name: "AdviceBox",
  components: { AppIcon },
  props: {
    advice: { type: Array as unknown as PropType<readonly [string, string]>, required: true },
    problems: { type: Array as PropType<ShownProblem[]>, default: () => [] },
    report: { type: String, default: "" },
  },
  methods: {
    text(problem: ShownProblem): string {
      const where = [problem.file, problem.line ? this.$t.install.line(problem.line) : ""].filter(Boolean).join(", ");
      const reason = this.$lang === "de" ? problem.de : problem.en;
      return problem.line ? `${where}${reason}` : [where, reason].filter(Boolean).join(": ");
    },
  },
});
</script>

<template>
  <div role="alert" class="flex gap-3 rounded-2xl bg-error-container p-4 text-on-error-container">
    <AppIcon name="error" />
    <div class="min-w-0 grow">
      <p class="font-semibold">{{ advice[0] }}</p>
      <p>{{ advice[1] }}</p>
      <ul v-if="problems.length" class="mt-2 list-disc pl-5">
        <li v-for="(problem, index) in problems" :key="index">{{ text(problem) }}</li>
      </ul>
      <details v-if="report" class="mt-2">
        <summary class="cursor-pointer font-semibold">{{ $t.install.report }}</summary>
        <pre class="mt-1 overflow-x-auto text-sm whitespace-pre-wrap">{{ report }}</pre>
      </details>
    </div>
  </div>
</template>
