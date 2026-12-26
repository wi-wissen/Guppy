<script lang="ts">
import { defineComponent, type PropType } from "vue";
import { formatDate, inventoryCsv, type InventoryEntry } from "../../installer/inventory";
import AppIcon from "../AppIcon.vue";

/** The tablets set up since the page was opened, to be saved as inventory.csv. */
export default defineComponent({
  name: "InventoryCard",
  components: { AppIcon },
  props: { entries: { type: Array as PropType<InventoryEntry[]>, required: true } },
  emits: { saved: () => true },
  methods: {
    formatDate,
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
        <p class="text-sm text-on-surface-variant">{{ $t.install.inventoryHint }}</p>
      </div>
      <button type="button" class="btn-tonal" @click="download"><AppIcon name="download" />{{ $t.install.download }}</button>
    </div>
    <div class="overflow-x-auto">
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
