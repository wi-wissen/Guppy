<script lang="ts">
import { defineComponent, type PropType } from "vue";
import { type Wifi } from "../../config/topics";
import TextField from "./TextField.vue";
import TickBox from "./TickBox.vue";

export interface Password {
  first: string;
  again: string;
}

/** What nobody but the school can know: the admin password, and the Wi-Fi if it likes. */
export default defineComponent({
  name: "BasicsForm",
  components: { TextField, TickBox },
  props: {
    part: { type: String as PropType<"password" | "wifi">, required: true },
    password: { type: Object as PropType<Password>, required: true },
    wifi: { type: Object as PropType<Wifi>, required: true },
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
    <template v-if="part === 'password'">
      <legend class="mb-1 text-lg font-semibold">{{ $t.basics.password }}</legend>
      <p class="mb-3 text-sm text-on-surface-variant">{{ $t.basics.passwordText }}</p>
      <div class="grid gap-3 sm:grid-cols-2">
        <TextField id="password" :label="$t.basics.password" :type="visible ? 'text' : 'password'" :model-value="password.first" @update:model-value="type({ first: $event })" />
        <TextField
          id="password-again" :label="$t.basics.passwordAgain" :type="visible ? 'text' : 'password'" :model-value="password.again" :wrong="differs"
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
    <TickBox v-if="(part === 'password' ? password.first : wifi.password)" v-model="visible" class="mt-1" :label="$t.basics.show" />
  </fieldset>
</template>
