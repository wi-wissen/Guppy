<script lang="ts">
import { defineComponent, markRaw, type PropType } from "vue";
import { type FreeApp, FreeApps } from "../../config/fdroid";

/** Finds a free app by its name or by what it does. */
export default defineComponent({
  name: "AppSearch",
  props: { chosen: { type: Array as PropType<string[]>, required: true } },
  emits: { choose: (app: FreeApp) => app.package.length > 0 },
  data: () => ({ text: "", list: null as FreeApps | null, state: "idle" as "idle" | "loading" | "failed", failedAt: 0 }),
  computed: {
    found(): FreeApp[] {
      return this.list?.search(this.text) ?? [];
    },
    /** Read out, too. */
    status(): string {
      if (this.text.trim().length < 2) return "";
      if (this.state === "failed") return this.$t.apps.searchFailed;
      if (!this.list) return this.$t.apps.searchLoading;
      return this.found.length ? this.$t.apps.searchFound(this.found.length) : this.$t.apps.searchNothing;
    },
  },
  methods: {
    async load(): Promise<void> {
      if (this.list || this.state === "loading") return;
      if (this.state === "failed" && Date.now() - this.failedAt < 3000) return; // not with every key
      this.state = "loading";
      try {
        // The icon of the page lies at the root of the site, whatever the address of this page.
        const icon = document.querySelector<HTMLLinkElement>("link[rel=icon]");
        this.list = markRaw(await FreeApps.load(new URL(".", icon?.href ?? location.href), this.$lang === "de"));
        this.state = "idle";
      } catch {
        this.state = "failed";
        this.failedAt = Date.now();
      }
    },
    choose(app: FreeApp): void {
      this.$emit("choose", app);
      this.text = "";
      (this.$refs.input as HTMLInputElement).focus();
    },
  },
});
</script>

<template>
  <div>
    <label for="app-search" class="mb-1 block text-sm font-semibold">{{ $t.apps.search }}</label>
    <input
      id="app-search" ref="input" v-model="text" type="search" class="field" :placeholder="$t.apps.searchExample" autocomplete="off" autocapitalize="none" spellcheck="false"
      data-testid="app-search" @focus="load" @input="load" @keydown.enter.prevent
    >
    <p role="status" class="text-sm text-on-surface-variant" :class="found.length ? 'sr-only' : { 'mt-2': status }">{{ status }}</p>
    <ul v-if="found.length" class="mt-2 grid gap-1 rounded-2xl bg-surface p-2" data-testid="app-found">
      <li v-for="app in found" :key="app.package" class="flex flex-wrap items-center gap-x-4 gap-y-2 rounded-xl px-2 py-2">
        <div class="min-w-0 grow basis-56">
          <p class="font-semibold wrap-anywhere">{{ app.name }}</p>
          <p class="text-sm text-on-surface-variant">{{ app.text }}</p>
          <p v-if="app.notes.length" class="text-sm">{{ app.notes.map((it) => $t.apps.notes[it]).join(" ") }}</p>
        </div>
        <span v-if="chosen.includes(app.package)" class="px-3 text-sm text-on-surface-variant">{{ $t.apps.chosen }}</span>
        <button v-else type="button" class="btn-tonal" :aria-label="$t.apps.choose(app.name)" @click="choose(app)">{{ $t.apps.chooseShort }}</button>
      </li>
    </ul>
  </div>
</template>
