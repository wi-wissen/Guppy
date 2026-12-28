<script lang="ts">
import { defineComponent } from "vue";
import AppIcon from "./AppIcon.vue";

/** How far Guppy is, for the navy head of a page. */
export default defineComponent({ name: "ConceptNote", components: { AppIcon } });
</script>

<template>
  <p class="flex max-w-3xl items-start gap-2 text-mist" data-testid="concept"><AppIcon name="science" class="mt-0.5 size-5" /><span><strong class="text-amber">Proof of Concept</strong>: {{ $t.common.concept }}</span></p>
</template>
