<script lang="ts">
import { defineComponent, type PropType } from "vue";
import { MAX_ITEMS, MAX_NAME, MAX_SETS } from "../../config/home";
import { type AppSet, type Choice, freeName, isGoodName, itemKey } from "../../layout/model";
import AppIcon from "../AppIcon.vue";
import TilePicture from "./TilePicture.vue";

/** The sets of apps that a teacher switches on from the classroom. */
export default defineComponent({
  name: "SetEditor",
  components: { AppIcon, TilePicture },
  props: {
    sets: { type: Array as PropType<AppSet[]>, required: true },
    choices: { type: Array as PropType<Choice[]>, required: true },
    disabled: Boolean,
  },
  emits: { change: (_sets: AppSet[]) => true },
  data: () => ({
    maxName: MAX_NAME,
    maxSets: MAX_SETS,
    maxItems: MAX_ITEMS,
    /** The set being edited; at: its place in the list, or -1 for a new one. */
    draft: null as { at: number; name: string; keys: string[] } | null,
  }),
  computed: {
    nameOk(): boolean {
      const draft = this.draft;
      return draft !== null && isGoodName(draft.name, this.sets.filter((_, at) => at !== draft.at).map((it) => it.name));
    },
    canSave(): boolean {
      const count = this.draft?.keys.length ?? 0;
      return this.nameOk && count > 0 && count <= MAX_ITEMS;
    },
  },
  watch: {
    /** Another file, or a step taken back. */
    sets() {
      this.draft = null;
    },
  },
  methods: {
    itemKey,
    names(set: AppSet): string {
      const labels = new Map(this.choices.map((it) => [itemKey(it.item), it.label]));
      return set.items.map((it) => labels.get(itemKey(it)) ?? it).join(", ");
    },
    async edit(at: number): Promise<void> {
      const set = this.sets[at];
      this.draft = {
        at, name: set?.name ?? freeName(this.sets.map((it) => it.name), this.$t.layout.setName), keys: set?.items.map(itemKey) ?? [],
      };
      await this.$nextTick();
      (this.$refs.name as HTMLInputElement).select();
    },
    save(): void {
      const draft = this.draft;
      if (!draft || !this.canSave) return;
      const set: AppSet = {
        name: draft.name.trim(), items: this.choices.filter((it) => draft.keys.includes(itemKey(it.item))).map((it) => it.item),
      };
      this.$emit("change", draft.at < 0 ? [...this.sets, set] : this.sets.map((it, at) => (at === draft.at ? set : it)));
      this.end();
    },
    remove(at: number): void {
      this.$emit("change", this.sets.filter((_, index) => index !== at));
      this.end();
    },
    async end(): Promise<void> {
      this.draft = null;
      await this.$nextTick();
      (this.$refs.heading as HTMLElement).focus({ preventScroll: true });
    },
  },
});
</script>

<template>
  <div class="mt-6 border-t border-outline-variant pt-5" data-testid="sets">
    <h3 ref="heading" tabindex="-1" class="text-lg">{{ $t.layout.sets }}</h3>
    <p class="mb-3 text-sm text-on-surface-variant">{{ $t.layout.setsHint }}</p>
    <ul v-if="sets.length" class="mb-3 grid gap-2">
      <li v-for="(set, at) in sets" :key="set.name" class="flex flex-wrap items-center gap-2 rounded-2xl bg-surface p-3">
        <div class="min-w-0 grow basis-48"><p class="font-semibold">{{ set.name }}</p><p class="text-sm text-on-surface-variant">{{ names(set) }}</p></div>
        <button type="button" class="btn-tonal px-4" :aria-label="$t.layout.editSet(set.name)" :disabled="disabled" @click="edit(at)">{{ $t.layout.edit }}</button>
        <button type="button" class="grid size-12 cursor-pointer place-items-center rounded-full hover:bg-surface-high" :aria-label="$t.layout.deleteSet(set.name)" :disabled="disabled" @click="remove(at)"><AppIcon name="delete" /></button>
      </li>
    </ul>
    <form v-if="draft" class="rounded-2xl bg-surface p-4" @submit.prevent="save">
      <label for="set-name" class="mb-1 block text-sm font-semibold">{{ $t.layout.setNameLabel }}</label>
      <input id="set-name" ref="name" v-model="draft.name" class="field" type="text" autocomplete="off" :maxlength="maxName" :aria-invalid="!nameOk" aria-describedby="set-rule">
      <p id="set-rule" class="mt-1 text-sm text-on-surface-variant">{{ $t.layout.nameRule }}</p>
      <fieldset class="my-3">
        <legend class="mb-1 text-sm font-semibold">{{ $t.layout.setItems }}</legend>
        <div class="grid max-h-80 gap-x-4 overflow-y-auto sm:grid-cols-2 lg:grid-cols-3">
          <label v-for="it in choices" :key="it.item" class="flex min-h-12 min-w-0 cursor-pointer items-center gap-3">
            <input v-model="draft.keys" type="checkbox" :value="itemKey(it.item)" class="size-5 shrink-0 accent-primary">
            <TilePicture :items="[it]" class="size-9" />
            <span class="min-w-0"><span class="block truncate">{{ it.label }}</span><span class="block truncate text-xs text-on-surface-variant">{{ it.item }}</span></span>
          </label>
        </div>
      </fieldset>
      <p v-if="draft.keys.length > maxItems" class="mb-2 text-sm text-error">{{ $t.layout.tooManyItems(maxItems) }}</p>
      <div class="flex flex-wrap gap-2">
        <button type="submit" class="btn-filled" :disabled="disabled || !canSave">{{ $t.layout.saveSet }}</button>
        <button type="button" class="btn-outlined" @click="end">{{ $t.install.cancel }}</button>
      </div>
    </form>
    <button v-else-if="sets.length < maxSets" type="button" class="btn-tonal" :disabled="disabled || !choices.length" data-testid="new-set" @click="edit(-1)">{{ $t.layout.newSet }}</button>
  </div>
</template>
