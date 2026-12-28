<script lang="ts">
import { defineComponent, type PropType } from "vue";
import type { ConfigFileName } from "../../config/checks";
import { checkFile } from "../../config/package";
import { EXAMPLES } from "../../docs/files";
import type { Docs } from "../../docs/pages";
import RichText from "./RichText.vue";

/** For experts: the smallest file, every key, a full example, and what the page says about common mistakes. */
export default defineComponent({
  name: "FileReference",
  components: { RichText },
  props: {
    name: { type: String as PropType<ConfigFileName>, required: true },
    keys: { type: Array as PropType<[key: string, text: string][]>, required: true },
    words: { type: Object as PropType<Docs["words"]>, required: true },
  },
  computed: {
    example() {
      return EXAMPLES[this.name];
    },
    mistakes(): { text: string; message: string }[] {
      return (this.example?.mistakes ?? []).map((text) => {
        const problem = checkFile(this.name, new TextEncoder().encode(text))[0]!;
        return { text, message: `${this.name}, ${this.$t.install.line(problem.line)}${this.$lang === "de" ? problem.de : problem.en}` };
      });
    },
  },
});
</script>

<template>
  <details class="card" :data-testid="`file-${name}`">
    <summary class="cursor-pointer text-lg font-semibold">{{ words.forExperts }} <code>{{ name }}</code></summary>
    <div class="mt-4 grid grid-cols-1 gap-5">
      <div v-if="example">
        <h3 class="mb-2">{{ words.smallest }}</h3>
        <pre class="overflow-x-auto rounded-2xl bg-surface p-4 text-sm" tabindex="0">{{ example.smallest }}</pre>
      </div>
      <div>
        <h3 class="mb-2">{{ words.keys }}</h3>
        <dl class="grid gap-3">
          <div v-for="[key, text] in keys" :key="key"><dt><code class="font-semibold break-words">{{ key }}</code></dt><dd class="text-on-surface-variant"><RichText :text="text" /></dd></div>
        </dl>
      </div>
      <div v-if="example?.full">
        <h3 class="mb-2">{{ words.full }}</h3>
        <pre class="overflow-x-auto rounded-2xl bg-surface p-4 text-sm" tabindex="0">{{ example.full }}</pre>
      </div>
      <div v-if="mistakes.length">
        <h3 class="mb-2">{{ words.mistakes }}</h3>
        <div v-for="it in mistakes" :key="it.text" class="mb-4">
          <pre class="overflow-x-auto rounded-2xl bg-surface p-4 text-sm" tabindex="0">{{ it.text }}</pre>
          <p class="mt-2 text-sm"><strong>{{ words.message }}</strong> {{ it.message }}</p>
        </div>
      </div>
    </div>
  </details>
</template>
