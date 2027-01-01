<script lang="ts">
import { defineComponent, type PropType } from "vue";
import { type Wifi } from "../../config/topics";
import TextField from "./TextField.vue";
import TickBox from "./TickBox.vue";

export interface Password {
  first: string;
  again: string;
}

/** What nobody but the school can know: the two passwords, and the Wi-Fi if it likes. */
export default defineComponent({
  name: "BasicsForm",
  components: { TextField, TickBox },
  props: {
    part: { type: String as PropType<"password" | "mainPassword" | "wifi">, required: true },
    /** The one of the part on show. */
    password: { type: Object as PropType<Password>, default: () => ({ first: "", again: "" }) },
    wifi: { type: Object as PropType<Wifi>, default: () => ({ ssid: "", password: "", hidden: false }) },
    /** What the rules say about it, "" if nothing. */
    problem: { type: String, default: "" },
    disabled: Boolean,
  },
  emits: {
    "update:password": (value: Password) => value !== null,
    "update:wifi": (value: Wifi) => value !== null,
  },
  data: () => ({ visible: false }),
  computed: {
    differs(): boolean {
      return this.password.again !== "" && this.password.first !== this.password.again;
    },
  },
  methods: {
    type(change: Partial<Password>): void {
      this.$emit("update:password", { ...this.password, ...change });
    },
    connect(change: Partial<Wifi>): void {
      this.$emit("update:wifi", { ...this.wifi, ...change });
    },
  },
});
</script>

<template>
  <fieldset :disabled="disabled">
    <template v-if="part !== 'wifi'">
      <legend class="mb-1 text-lg font-semibold">{{ $t.basics[part] }}</legend>
      <p class="mb-3 text-sm text-on-surface-variant">{{ $t.basics[`${part}Text`] }}</p>
      <div class="grid gap-3 sm:grid-cols-2">
        <TextField :id="part" :label="$t.basics[part]" :type="visible ? 'text' : 'password'" :model-value="password.first" @update:model-value="type({ first: $event })" />
        <TextField
          :id="`${part}-again`" :label="$t.basics[`${part}Again`]" :type="visible ? 'text' : 'password'" :model-value="password.again" :wrong="differs"
          :hint="differs ? $t.basics.passwordDiffers : ''" @update:model-value="type({ again: $event })"
        />
      </div>
    </template>
    <template v-else>
      <legend class="mb-1 text-lg font-semibold">{{ $t.basics.wifi }}</legend>
      <p class="mb-3 text-sm text-on-surface-variant">{{ $t.basics.wifiText }}</p>
      <div class="grid gap-3 sm:grid-cols-2">
        <TextField id="ssid" :label="$t.basics.ssid" :model-value="wifi.ssid" @update:model-value="connect({ ssid: $event })" />
        <TextField
          id="wifi-password" :label="$t.basics.wifiPassword" :type="visible ? 'text' : 'password'" :model-value="wifi.password"
          @update:model-value="connect({ password: $event })"
        />
      </div>
      <TickBox v-if="wifi.ssid" class="mt-1" :model-value="wifi.hidden" :label="$t.basics.hidden" @update:model-value="connect({ hidden: $event })" />
    </template>
    <p v-if="problem" class="mt-2 text-sm text-error" role="status">{{ problem }}</p>
    <TickBox v-if="(part === 'wifi' ? wifi.password : password.first)" v-model="visible" class="mt-1" :label="$t.basics.show" />
  </fieldset>
</template>
