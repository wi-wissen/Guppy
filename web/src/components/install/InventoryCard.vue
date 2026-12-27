<script lang="ts">
import { defineComponent, type PropType } from "vue";
import { formatDate, inventoryCsv, type InventoryEntry, parseInventory } from "../../installer/inventory";
import AppIcon from "../AppIcon.vue";

/** The tablets set up since the page was opened, to be saved as inventory.csv. */
export default defineComponent({
  name: "InventoryCard",
  components: { AppIcon },
  props: { entries: { type: Array as PropType<InventoryEntry[]>, required: true } },
  emits: { saved: () => true, load: (entries: InventoryEntry[]) => entries.length >= 0 },
  data: () => ({ wrong: false }),
  methods: {
    formatDate,
    async chosen(event: Event): Promise<void> {
      const input = event.target as HTMLInputElement;
      const file = input.files?.[0];
      input.value = "";
      if (!file) return;
      const entries = parseInventory(await file.text());
      this.wrong = entries === null;
      if (entries) this.$emit("load", entries);
    },
    download(): void {
      const blob = new Blob([inventoryCsv(this.entries, this.$lang === "de")], { type: "text/csv;charset=utf-8" });
      const link = document.createElement("a");
      link.href = URL.createObjectURL(blob);
      link.download = "inventory.csv";
      link.click();
      setTimeout(() => URL.revokeObjectURL(link.href), 10_000);
      this.$emit("saved");
    },
  },
});
</script>

<template>
  <section class="card" aria-labelledby="inventory-title">
    <div class="mb-4 flex flex-wrap items-center justify-between gap-3">
      <div>
        <h2 id="inventory-title" class="text-xl">{{ $t.install.inventory }}</h2>
        <p class="text-sm text-on-surface-variant">{{ entries.length ? $t.install.inventoryHint : $t.install.inventoryEmpty }}</p>
        <p v-if="wrong" class="text-sm text-error" role="alert">{{ $t.install.inventoryWrong }}</p>
      </div>
      <label class="btn-outlined ml-auto has-focus-visible:outline-3 has-focus-visible:outline-primary">
        <AppIcon name="upload_file" />{{ $t.install.inventoryLoad }}
        <input type="file" accept=".csv" class="sr-only" data-testid="inventory" @change="chosen">
      </label>
      <button v-if="entries.length" type="button" class="btn-tonal" @click="download"><AppIcon name="download" />{{ $t.install.download }}</button>
    </div>
    <div v-if="entries.length" class="overflow-x-auto" tabindex="0" role="group" aria-labelledby="inventory-title">
      <table class="w-full text-left text-sm">
        <thead><tr class="border-b border-outline-variant"><th v-for="name in $t.install.inventoryColumns" :key="name" scope="col" class="py-2 pr-4">{{ name }}</th></tr></thead>
        <tbody>
          <tr v-for="it in entries" :key="it.serial" class="border-b border-outline-variant last:border-0">
            <td class="py-2 pr-4 font-semibold">{{ it.name }}</td><td class="py-2 pr-4">{{ it.model }}</td><td class="py-2 pr-4">{{ it.serial }}</td>
            <td class="py-2 pr-4">{{ it.version }}</td><td class="py-2 pr-4 whitespace-nowrap">{{ formatDate(it.date) }}</td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
</template>
