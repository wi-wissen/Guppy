<script lang="ts">
import { defineComponent } from "vue";
import { type Piece, pieces } from "../../docs/pages";

/** A text with code, bold words and links. */
export default defineComponent({
  name: "RichText",
  props: { text: { type: String, required: true } },
  computed: {
    parts(): Piece[] {
      return pieces(this.text);
    },
  },
  methods: {
    away: (to: string): boolean => to.startsWith("https://"),
    /** Every page of the documentation lies two folders deep. */
    href(to: string): string {
      return this.away(to) ? to : to.startsWith("/") ? `../..${to}` : `../${to}/`;
    },
  },
});
</script>

<template>
  <span><template v-for="(part, index) in parts" :key="index"><code v-if="part.kind === 'code'" class="rounded bg-surface-high px-1 py-0.5 text-[0.9em] break-words">{{ part.text }}</code><strong v-else-if="part.kind === 'bold'">{{ part.text }}</strong><a v-else-if="part.kind === 'link'" class="link" :href="href(part.to)" :target="away(part.to) ? '_blank' : undefined" :rel="away(part.to) ? 'noopener noreferrer' : undefined">{{ part.text }}</a><template v-else>{{ part.text }}</template></template></span>
</template>
