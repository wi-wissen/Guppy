<script lang="ts">
import { defineComponent } from "vue";

export default defineComponent({ name: "SiteFooter" });
</script>

<template>
  <footer class="mt-16 bg-surface-high py-8 text-sm text-on-surface-variant">
    <div class="wrap-page flex flex-wrap justify-between gap-x-8 gap-y-3">
      <p>{{ $t.common.privacy }}<br>{{ $t.common.license }}</p>
      <p class="flex flex-wrap gap-x-6 gap-y-2">
        <a class="link" href="https://github.com/wi-wissen/guppy">{{ $t.common.source }}</a>
        <a class="link" href="https://goldfish-os.de/">{{ $t.common.goldfish }}</a>
      </p>
    </div>
  </footer>
</template>
