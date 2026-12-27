<script lang="ts">
import { defineComponent, type PropType } from "vue";
import { MAX_TABLETS, readTablets, type TabletList } from "../../installer/known";
import AppIcon from "../AppIcon.vue";

const SHOWN = 8;

/** For the QR code: the list of tablets that find their number by themselves. */
export default defineComponent({
  name: "TabletsCard",
  components: { AppIcon },
  props: {
    list: { type: Object as PropType<TabletList | null>, default: null },
    /** Only this room goes into the code; empty: all. */
    room: { type: String, required: true },
    disabled: Boolean,
  },
  emits: { list: (list: TabletList | null) => list === null || list.tablets.length >= 0, room: (room: string) => room.length >= 0 },
  data: () => ({ wrong: false }),
  computed: {
    rooms(): string[] {
      return [...new Set(this.list?.tablets.map((it) => it.room))].sort();
    },
    problems(): string[] {
      const t = this.$t.qr.listProblems;
      const problems = this.list?.problems ?? [];
      const lines = problems.slice(0, SHOWN).map((it) => this.$t.install.line(it.line) + t[it.code](it.other));
      return problems.length > SHOWN ? [...lines, this.$t.qr.listMore(problems.length - SHOWN)] : lines;
    },
    tooMany(): boolean {
      return (this.list?.tablets.length ?? 0) > MAX_TABLETS;
    },
  },
  methods: {
    async chosen(event: Event): Promise<void> {
      const input = event.target as HTMLInputElement;
      const file = input.files?.[0];
      // Empty again, so that the same corrected file can be chosen once more.
      input.value = "";
      if (!file) return;
      const list = await readTablets(await file.text());
      this.wrong = !list?.tablets.length;
      this.$emit("list", this.wrong ? null : list);
    },
    remove(): void {
      this.wrong = false;
      this.$emit("list", null);
      (this.$refs.choose as HTMLInputElement).focus({ preventScroll: true });
    },
  },
});
</script>

<template>
  <section class="card" aria-labelledby="tablets-title">
    <h2 id="tablets-title" class="mb-1 text-xl">{{ $t.qr.list }}</h2>
    <p class="mb-4 text-sm text-on-surface-variant">{{ $t.qr.listHint }}</p>
    <div class="flex flex-wrap items-center gap-3">
      <label class="btn-outlined has-focus-visible:outline-3 has-focus-visible:outline-primary">
        <AppIcon name="upload_file" />{{ $t.qr.listChoose }}
        <input ref="choose" type="file" accept=".csv,.txt" class="sr-only" data-testid="tablets" :disabled="disabled" @change="chosen">
      </label>
      <button v-if="list" type="button" class="btn-tonal" :disabled="disabled" @click="remove"><AppIcon name="close" />{{ $t.qr.listRemove }}</button>
    </div>
    <p v-if="wrong" class="mt-3 text-sm text-error" role="alert">{{ $t.qr.listWrong }}</p>
    <div role="status">
      <p v-if="list" class="mt-3 font-semibold" data-testid="tablets-count">{{ $t.qr.listCount(list.tablets.length, rooms.length) }}</p>
    </div>
    <div v-if="problems.length || tooMany" role="alert" class="mt-2 text-sm text-error" data-testid="tablets-problems">
      <p v-if="tooMany">{{ $t.qr.listTooMany }}</p>
      <ul class="grid gap-1"><li v-for="text in problems" :key="text">{{ text }}</li></ul>
    </div>
    <template v-if="list && rooms.length > 1">
      <label for="tablets-room" class="mt-4 mb-1 block text-sm font-semibold">{{ $t.qr.listRoom }}</label>
      <select id="tablets-room" class="field" :value="room" :disabled="disabled" @change="$emit('room', ($event.target as HTMLSelectElement).value)">
        <option value="">{{ $t.qr.listAll }}</option>
        <option v-for="it in rooms" :key="it" :value="it">{{ it }}</option>
      </select>
    </template>
    <p v-if="list" class="mt-3 text-sm text-on-surface-variant">{{ $t.qr.listRole }}</p>
  </section>
</template>
