<script lang="ts">
import { defineComponent, type PropType } from "vue";
import { type Right, RIGHTS } from "../../installer/rights";
import AppIcon from "../AppIcon.vue";

/** A tablet that is set up already: which rights it has, and a button for those it lacks. */
export default defineComponent({
  name: "RightsPanel",
  components: { AppIcon },
  props: {
    missing: { type: Array as PropType<Right[]>, required: true },
    running: Boolean,
  },
  emits: { add: () => true },
  data: () => ({ rights: RIGHTS }),
});
</script>

<template>
  <div data-testid="rights">
    <p class="font-semibold">{{ missing.length ? $t.rights.found : $t.rights.complete }}</p>
    <p class="text-on-surface-variant">{{ $t.rights.text }}</p>
    <ul class="my-4 grid gap-2">
      <li v-for="right in rights" :key="right" class="flex items-center gap-3">
        <AppIcon :name="missing.includes(right) ? 'close' : 'check_circle'" :class="missing.includes(right) ? 'text-error' : 'text-success'" />
        <span class="grow">{{ $t.rights.names[right] }}</span>
        <span class="text-sm font-semibold">{{ missing.includes(right) ? $t.rights.missing : $t.rights.there }}</span>
      </li>
    </ul>
    <p class="mb-4 flex items-start gap-2 text-sm"><AppIcon name="restart_alt" class="size-5" />{{ $t.rights.restart }}</p>
    <button type="button" class="btn-filled" :disabled="running" data-testid="add-rights" @click="$emit('add')">
      {{ running ? $t.rights.running : missing.length ? $t.rights.add : $t.rights.close }}
    </button>
  </div>
</template>
