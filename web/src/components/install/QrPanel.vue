<script lang="ts">
import { encode } from "uqr";
import { defineComponent, markRaw, type PropType } from "vue";
import type { ConfigFileName } from "../../config/checks";
import { type DeviceIdentity, deviceName, wifiOf } from "../../config/package";
import { readDesktop, readPassword, writeDesktop } from "../../config/topics";
import {
  bestQr, EASY_QR_BYTES, hashPassword, MAX_QR_BYTES, MIN_OPEN_PASSWORD, newSetupCode, OPEN_BY_DEFAULT, openText, type QrContent, seal,
} from "../../installer/qr";
import type { Release } from "../../installer/release";
import { SWITCHES } from "../../installer/switches";
import AppIcon from "../AppIcon.vue";
import TickBox from "../setup/TickBox.vue";
import AdviceBox from "./AdviceBox.vue";

/** An open code is a secret on a screen: it goes away by itself. */
const VISIBLE_MS = 3 * 60_000;

/** The path of all dark squares, for one SVG path with one unit per square. */
const squares = (data: boolean[][]): string =>
  data.flatMap((row, y) => row.flatMap((dark, x) => (dark ? [`M${x} ${y}h1v1h-1z`] : []))).join("");

interface Made {
  path: string;
  size: number;
  bytes: number;
  /** "" for an open code. */
  code: string;
  /** Of the tablet, "" for the whole school. */
  name: string;
  layoutLeftOut: boolean;
  pictureLeftOut: boolean;
}

/** One QR code for one tablet, or one for the whole school. */
export default defineComponent({
  name: "QrPanel",
  components: { AdviceBox, AppIcon, TickBox },
  props: {
    files: { type: Object as PropType<ReadonlyMap<ConfigFileName, Uint8Array>>, required: true },
    identity: { type: Object as PropType<DeviceIdentity>, required: true },
    release: { type: Object as PropType<Release | null>, default: null },
    /** Where the app lies on this site. */
    apk: { type: Object as PropType<URL | null>, default: null },
    signer: { type: String, required: true },
    preview: Boolean,
    /** Nothing is missing and everything is saved. */
    ready: Boolean,
  },
  emits: { next: () => true },
  data: () => ({
    /** What somebody has chosen, null for the usual. */
    chosen: null as boolean | null,
    making: false,
    made: null as Made | null,
    tooLarge: false,
    hidden: false,
    timer: 0,
    /** The whole school: the setup code stands in place of the QR code, never beside it. */
    showsCode: false,
    /** Hashing takes a moment, and the next tablet gets the same. */
    hashed: { password: "", hash: "" },
  }),
  computed: {
    oneTablet(): boolean {
      return this.identity.room.trim() !== "" && this.identity.number.trim() !== "";
    },
    sealed(): boolean {
      return this.chosen ?? !OPEN_BY_DEFAULT[this.oneTablet ? "tablet" : "school"];
    },
    password(): string {
      return readPassword(this.files.get("admin.json") ?? null);
    },
    weak(): boolean {
      return !this.sealed && this.password !== "" && this.password.length < MIN_OPEN_PASSWORD;
    },
    wifi(): ReturnType<typeof wifiOf> {
      const network = this.files.get("network.json");
      return network ? wifiOf(network) : null;
    },
    switches(): (typeof SWITCHES)[keyof typeof SWITCHES] {
      return SWITCHES[this.$lang];
    },
    steps(): string[] {
      const t = this.$t.qr;
      const typed = this.oneTablet ? (this.sealed ? [t.typeCode] : []) : [this.sealed ? t.typeAll : t.typeName];
      return [...t.how, ...typed, this.switches.step, t.ready];
    },
  },
  watch: {
    files: "forget",
    identity: "forget",
    sealed: "forget",
  },
  mounted() {
    window.addEventListener("blur", this.hide);
    document.addEventListener("visibilitychange", this.hide);
  },
  beforeUnmount() {
    window.removeEventListener("blur", this.hide);
    document.removeEventListener("visibilitychange", this.hide);
    clearTimeout(this.timer);
  },
  methods: {
    forget(): void {
      this.made = null;
      this.tooLarge = this.showsCode = false;
      clearTimeout(this.timer);
    },
    hide(): void {
      if (this.made && !this.made.code) this.hidden = true;
    },
    show(): void {
      this.hidden = false;
      clearTimeout(this.timer);
      this.timer = window.setTimeout(this.hide, VISIBLE_MS);
    },
    choose(sealed: boolean): void {
      this.chosen = sealed;
    },
    async content(): Promise<{ content: QrContent; pictureLeftOut: boolean }> {
      if (this.hashed.password !== this.password) this.hashed = { password: this.password, hash: await hashPassword(this.password) };
      const files = new Map([...this.files].filter(([name]) => name !== "device.json" && name !== "admin.json"));
      const desktop = files.get("desktop.json") ?? null;
      const look = readDesktop(desktop);
      if (look.wallpaper) {
        const without = writeDesktop({ ...look, wallpaper: "" }, desktop);
        if (without) files.set("desktop.json", without);
        else files.delete("desktop.json");
      }
      const part = (text: string) => text.trim().toLowerCase() || undefined;
      const { room, number, role } = this.identity;
      return { content: { room: part(room), number: part(number), role, admin: this.hashed.hash, files }, pictureLeftOut: look.wallpaper !== "" };
    },
    async make(): Promise<void> {
      if (!this.ready || this.weak || this.making || !this.apk) return;
      this.making = true;
      this.forget();
      const { files, identity, sealed } = this;
      try {
        const code = sealed ? newSetupCode() : "";
        const { content, pictureLeftOut } = await this.content();
        const { bytes, layoutLeftOut } = await bestQr(this.apk, this.signer, this.wifi, content, code ? (it) => seal(it, code) : openText);
        // Something was changed meanwhile: this code is of yesterday.
        if (files !== this.files || identity !== this.identity || sealed !== this.sealed) return;
        if (bytes.length > MAX_QR_BYTES) {
          this.tooLarge = true;
          return;
        }
        // As bytes, so that umlauts stay UTF-8.
        const { data, size } = encode([...bytes], { ecc: "L", border: 4 });
        this.made = markRaw({
          path: squares(data), size, bytes: bytes.length, code, name: this.oneTablet ? deviceName(identity) : "", layoutLeftOut, pictureLeftOut,
        });
        this.show();
        // The button is gone. Enter goes on with the next tablet, or leads to the setup code.
        await this.$nextTick();
        (this.$refs.next as HTMLElement | undefined)?.focus({ preventScroll: true });
      } finally {
        this.making = false;
      }
    },
    /** The number counts up, and the code of the next tablet follows. */
    async next(): Promise<void> {
      this.$emit("next");
      await this.$nextTick();
      await this.make();
    },
    dense: (made: Made): boolean => made.bytes > EASY_QR_BYTES,
    print: () => window.print(),
  },
});
</script>

<template>
  <div>
    <div class="print:hidden">
      <p class="mb-1 font-semibold" data-testid="qr-for">{{ oneTablet ? $t.qr.forTablet : $t.qr.forSchool }}</p>
      <p class="mb-3 text-sm text-on-surface-variant">{{ oneTablet ? $t.qr.forTabletText : $t.qr.forSchoolText }}</p>
      <TickBox class="mb-3" :model-value="sealed" :label="$t.qr.protect" :text="$t.qr.protectText" data-testid="protect" @update:model-value="choose" />
      <p v-if="weak" class="mb-3 flex items-start gap-2 text-sm text-error" role="status" data-testid="weak"><AppIcon name="warning" class="size-5" />{{ $t.qr.weak }}</p>
    </div>

    <template v-if="made">
      <p v-if="made.name" class="mb-2 text-center text-4xl font-extrabold print:hidden" data-testid="qr-name">{{ made.name }}</p>
      <div v-if="showsCode" class="rounded-2xl bg-surface p-5 text-center" data-testid="code-view">
        <p class="text-sm font-semibold">{{ $t.qr.code }}</p>
        <p class="my-3 font-mono text-4xl font-bold tracking-wider" data-testid="code">{{ made.code }}</p>
        <p class="text-sm">{{ $t.qr.codeHint }}</p>
      </div>
      <button v-else-if="hidden" type="button" class="flex aspect-square w-full cursor-pointer flex-col items-center justify-center gap-3 rounded-2xl bg-surface-high font-semibold print:hidden" data-testid="show-again" @click="show">
        <AppIcon name="lock" />{{ $t.qr.showAgain }}
      </button>
      <!-- Always dark on white: cameras need it, also in dark mode. An open code is not for paper. -->
      <svg v-else :viewBox="`0 0 ${made.size} ${made.size}`" class="w-full rounded-2xl bg-white" :class="{ 'print:hidden': !made.code }" role="img" :aria-label="$t.qr.alt" shape-rendering="crispEdges" data-testid="qr">
        <path :d="made.path" fill="#000" />
      </svg>
      <div class="print:hidden">
        <p v-if="!made.code" class="mt-3 flex items-start gap-2 rounded-2xl bg-primary-container p-3 text-sm text-on-primary-container" data-testid="open-warning"><AppIcon name="warning" class="size-5" />{{ $t.qr.openWarning }}</p>
        <p v-if="made.layoutLeftOut" class="mt-3 flex items-start gap-2 rounded-2xl bg-primary-container p-3 text-sm text-on-primary-container" data-testid="layout-left-out"><AppIcon name="warning" class="size-5" />{{ files.has("server.json") ? $t.layout.qrFromServer : $t.layout.qrLeftOut }}</p>
        <p v-if="made.pictureLeftOut" class="mt-3 flex items-start gap-2 text-sm"><AppIcon name="image" class="size-5" />{{ $t.qr.pictureLeftOut }}</p>
        <p v-if="dense(made)" class="mt-3 flex items-start gap-2 text-sm"><AppIcon name="info" class="size-5" />{{ $t.qr.dense }}</p>
        <p v-if="wifi && made.code" class="mt-3 flex items-start gap-2 text-sm"><AppIcon name="wifi" class="size-5" />{{ $t.qr.readable(wifi.ssid) }}</p>
        <p v-if="preview" class="mt-3 flex items-start gap-2 text-sm"><AppIcon name="science" class="size-5" />{{ $t.qr.preview }}</p>
        <div class="mt-5 flex flex-wrap gap-3">
          <button v-if="made.name" ref="next" type="button" class="btn-filled" data-testid="next-code" @click="next">{{ $t.qr.next }}<AppIcon name="arrow_forward" /></button>
          <button v-if="made.code" :ref="made.name ? undefined : 'next'" type="button" class="btn-tonal" data-testid="toggle-code" @click="showsCode = !showsCode">{{ showsCode ? $t.qr.showQr : $t.qr.showCode }}</button>
          <button v-if="made.code && !showsCode" type="button" class="btn-tonal" data-testid="print" @click="print">{{ $t.qr.print }}</button>
        </div>
      </div>
    </template>
    <template v-else>
      <AdviceBox v-if="tooLarge" class="mb-4" :advice="[$t.qr.tooLarge, '']" data-testid="too-large" />
      <button type="button" class="btn-filled" :disabled="!ready || weak || making" data-testid="make" @click="make">{{ making ? $t.qr.making : $t.qr.make }}</button>
    </template>

    <div class="mt-6 border-t border-outline-variant pt-5 print:hidden">
      <h3 class="mb-3 text-lg">{{ $t.qr.howTitle }}</h3>
      <ol class="grid gap-2 text-sm">
        <li v-for="(step, index) in steps" :key="step" class="flex gap-3">
          <span class="grid size-6 shrink-0 place-items-center rounded-full bg-surface-high font-semibold" aria-hidden="true">{{ index + 1 }}</span>{{ step }}
        </li>
      </ol>
      <details class="mt-4" data-testid="add-later">
        <summary class="cursor-pointer font-semibold">{{ switches.laterTitle }}</summary>
        <p class="my-2 text-sm">{{ switches.later }}</p>
        <ol class="grid list-decimal gap-1 pl-6 text-sm"><li v-for="step in $t.rights.how" :key="step">{{ step }}</li></ol>
      </details>
      <p class="mt-4 flex items-start gap-2 text-sm text-on-surface-variant"><AppIcon name="info" class="size-5" />{{ $t.qr.playProtect }}</p>
    </div>
  </div>
</template>
