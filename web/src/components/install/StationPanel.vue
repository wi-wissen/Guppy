<script lang="ts">
import { defineComponent, type PropType } from "vue";
import type { IconName } from "../../assets/icons";
import { type DeviceIdentity, deviceName, type wifiOf } from "../../config/package";
import { qrText } from "../../installer/qr";
import type { RowState, StationRow } from "../../installer/station";
import AppIcon from "../AppIcon.vue";
import AdviceBox from "./AdviceBox.vue";
import QrPicture from "./QrPicture.vue";

const ICONS: Record<RowState, IconName> = {
  approval: "touch_app", name: "badge", running: "cable", done: "check_circle", old: "info", gone: "link_off", failed: "error",
};
const TONES: Record<RowState, string> = {
  approval: "bg-primary-container text-on-primary-container", name: "bg-primary-container text-on-primary-container", running: "bg-surface",
  done: "bg-success-container text-on-success-container", old: "bg-surface", gone: "bg-primary-container text-on-primary-container",
  failed: "bg-error-container text-on-error-container",
};
const SAMSUNG = 0x04e8;

/** One row per tablet on the cable, and what the person has to do. */
export default defineComponent({
  name: "StationPanel",
  components: { AdviceBox, AppIcon, QrPicture },
  props: {
    rows: { type: Array as PropType<readonly StationRow[]>, required: true },
    started: Boolean,
    /** Nothing is missing. */
    ready: Boolean,
    /** The name for the next tablet, "" if none is typed. */
    next: { type: String, required: true },
    /** Somebody else has it. */
    taken: Boolean,
    /** Free again, because a tablet was given up. */
    freed: { type: String, default: "" },
    /** For the code of new tablets. Null: there is no app on this site. */
    apk: { type: Object as PropType<URL | null>, default: null },
    signer: { type: String, required: true },
    wifi: { type: Object as PropType<ReturnType<typeof wifiOf>>, default: null },
  },
  emits: { start: () => true, stop: () => true, add: () => true, retry: (key: string) => key.length > 0, giveUp: (key: string) => key.length > 0, saveList: () => true },
  data: () => ({ icons: ICONS, tones: TONES }),
  computed: {
    busy(): boolean {
      return this.rows.some((it) => it.state === "running");
    },
    finished(): number {
      return this.rows.filter((it) => it.state === "done").length;
    },
    code(): Uint8Array | null {
      return this.apk && this.signer ? new TextEncoder().encode(qrText(this.apk, this.signer, this.wifi, null)) : null;
    },
    /** For the administration of this computer: which tablets this site may see without a question. */
    policy(): string {
      const makers = [...new Set(this.rows.map((it) => it.vendorId).filter((it) => it > 0))];
      return JSON.stringify([{ devices: (makers.length ? makers : [SAMSUNG]).map((it) => ({ vendor_id: it })), urls: [location.origin] }]);
    },
  },
  methods: {
    name: (identity: DeviceIdentity | null): string => (identity ? deviceName(identity) : ""),
    text(row: StationRow): string {
      if (row.state === "done" && row.missingSwitches.length) return this.$t.station.almost;
      return this.$t.station.states[row.state];
    },
  },
});
</script>

<template>
  <div>
    <p class="mb-4 text-sm text-on-surface-variant">{{ $t.station.text }}</p>
    <details v-if="code" class="mb-4 border-b border-outline-variant pb-4" data-testid="station-code">
      <summary class="cursor-pointer font-semibold">{{ $t.station.codeTitle }}</summary>
      <p class="my-3 text-sm">{{ $t.station.codeText }}</p>
      <QrPicture :bytes="code" :label="$t.qr.alt" class="mx-auto max-w-80" />
      <p v-if="!wifi" class="mt-3 flex items-start gap-2 text-sm"><AppIcon name="wifi" class="size-5" />{{ $t.station.codeNoWifi }}</p>
    </details>

    <template v-if="started">
      <p class="rounded-2xl p-4 text-center" :class="next && !taken ? 'bg-surface' : 'bg-primary-container text-on-primary-container'" role="status" data-testid="next-name">
        <span class="block text-sm">{{ next ? $t.station.next : $t.station.noName }}</span>
        <strong v-if="next" class="text-3xl">{{ next }}</strong>
        <span v-if="taken" class="block text-sm font-semibold">{{ $t.install.nameUsed(next) }}</span>
        <span v-else-if="freed && freed === next" class="block text-sm">{{ $t.station.freed(freed) }}</span>
      </p>
      <ul class="mt-4 grid gap-3" :aria-label="$t.station.list">
        <li v-for="row in rows" :key="row.key" class="rounded-2xl p-4" :class="tones[row.state]" data-testid="station-row" :data-state="row.state">
          <div class="flex items-start gap-3">
            <AppIcon :name="icons[row.state]" />
            <div class="min-w-0 grow">
              <p v-if="row.identity" class="text-xl font-extrabold">{{ name(row.identity) }}</p>
              <p class="font-semibold">{{ text(row) }}</p>
              <p v-if="row.state === 'running'" class="text-sm">{{ $t.station.working }}</p>
              <p class="truncate text-sm">{{ [row.model, row.serial].filter(Boolean).join(" · ") }}</p>
            </div>
          </div>
          <progress
            v-if="row.state === 'running'" max="1" :value="row.progress" :aria-label="name(row.identity)"
            class="mt-3 block h-1 w-full appearance-none overflow-hidden rounded-full bg-surface-high [&::-moz-progress-bar]:bg-primary [&::-webkit-progress-bar]:bg-surface-high [&::-webkit-progress-value]:bg-primary"
          />
          <template v-if="row.state === 'failed' || row.state === 'gone'">
            <AdviceBox v-if="row.failure && row.state === 'failed'" class="mt-3" :advice="$t.install.failures[row.failure.code]" :problems="row.failure.problems" :report="row.failure.output" />
            <AdviceBox v-else-if="row.connection" class="mt-3" :advice="$t.install.connection[row.connection]" />
            <div class="mt-3 flex flex-wrap gap-2">
              <button v-if="row.state === 'failed'" type="button" class="btn border border-current" @click="$emit('retry', row.key)"><AppIcon name="refresh" />{{ $t.install.retry }}</button>
              <button type="button" class="btn border border-current" @click="$emit('giveUp', row.key)">{{ $t.station.giveUp }}</button>
            </div>
          </template>
        </li>
      </ul>
      <p v-if="!rows.length" class="mt-4 flex items-center gap-3"><AppIcon name="usb" class="text-primary" />{{ $t.station.waiting }}</p>
      <div class="mt-4 flex flex-wrap gap-3">
        <button type="button" class="btn-filled" data-testid="station-add" @click="$emit('add')"><AppIcon name="usb" />{{ $t.station.add }}</button>
        <button type="button" class="btn-outlined" :disabled="busy" data-testid="station-stop" @click="$emit('stop')">{{ $t.station.stop }}</button>
      </div>
    </template>
    <button v-else type="button" class="btn-filled" :disabled="!ready" data-testid="station-start" @click="$emit('start')"><AppIcon name="play_arrow" />{{ $t.station.start }}</button>
    <div v-if="finished" class="mt-4 flex flex-wrap items-center justify-between gap-3 rounded-2xl bg-surface p-4">
      <p data-testid="station-count">{{ $t.station.count(finished) }}</p>
      <button type="button" class="btn-tonal" data-testid="station-save" @click="$emit('saveList')"><AppIcon name="download" />{{ $t.install.download }}</button>
    </div>

    <details class="mt-5 border-t border-outline-variant pt-4 text-sm">
      <summary class="cursor-pointer text-base font-semibold">{{ $t.station.policyTitle }}</summary>
      <p class="my-2">{{ $t.station.policyText }}</p>
      <code class="block rounded-lg bg-surface p-3 break-all select-all" data-testid="policy">{{ policy }}</code>
      <p class="mt-2">{{ $t.station.policyWarning }}</p>
    </details>
  </div>
</template>
