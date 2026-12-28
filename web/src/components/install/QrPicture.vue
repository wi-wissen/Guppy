<script lang="ts">
import { encode } from "uqr";
import { defineComponent, type PropType } from "vue";

/** A QR code. Always dark on white: cameras need it, also in dark mode. */
export default defineComponent({
  name: "QrPicture",
  props: {
    /** As bytes, so that umlauts stay UTF-8. */
    bytes: { type: Object as PropType<Uint8Array>, required: true },
    label: { type: String, required: true },
  },
  computed: {
    picture(): { path: string; size: number } {
      const { data, size } = encode([...this.bytes], { ecc: "L", border: 4 });
      // One path for all dark squares, with one unit per square.
      return { path: data.flatMap((row, y) => row.flatMap((dark, x) => (dark ? [`M${x} ${y}h1v1h-1z`] : []))).join(""), size };
    },
  },
});
</script>

<template>
  <svg :viewBox="`0 0 ${picture.size} ${picture.size}`" class="w-full rounded-2xl bg-white" role="img" :aria-label="label" shape-rendering="crispEdges">
    <path :d="picture.path" fill="#000" />
  </svg>
</template>
