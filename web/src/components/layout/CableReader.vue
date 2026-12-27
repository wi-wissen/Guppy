<script lang="ts">
import { defineComponent, markRaw, type PropType } from "vue";
import AdviceBox from "../install/AdviceBox.vue";
import AppIcon from "../AppIcon.vue";
import { arrangementOf, restart } from "../../tablet/arrangement";
import { type ConnectPhase, ConnectionError, type ConnectionProblem, type Tablet, type TabletConnector } from "../../tablet/tablet";

/** Reads the start screen of a tablet over USB. Afterwards the tablet can be restarted, so that USB debugging is closed. */
export default defineComponent({
  name: "CableReader",
  components: { AdviceBox, AppIcon },
  props: {
    /** Null: this browser reaches no USB devices. */
    connector: { type: Function as PropType<(() => Promise<TabletConnector>) | null>, default: null },
    disabled: Boolean,
  },
  emits: { read: (_bytes: Uint8Array) => true },
  data: () => ({
    connecting: null as AbortController | null,
    phase: null as ConnectPhase | null,
    problem: null as ConnectionProblem | "noArrangement" | null,
    /** Still connected after reading. */
    tablet: null as Tablet | null,
    model: "",
    restarted: false,
  }),
  computed: {
    advice(): readonly [string, string] | null {
      if (!this.problem) return null;
      return this.problem === "noArrangement" ? this.$t.layout.cableNoAnswer : this.$t.install.connection[this.problem];
    },
    message(): string {
      const t = this.$t.layout;
      if (this.connecting) return this.phase ? this.$t.install.phases[this.phase] : t.cableReading;
      return this.restarted ? t.cableRestarted(this.model) : this.tablet ? t.cableOpen(this.model) : "";
    },
  },
  beforeUnmount() {
    this.connecting?.abort();
    void this.tablet?.close();
  },
  methods: {
    async read(): Promise<void> {
      if (this.connecting || !this.connector) return;
      const stop = new AbortController();
      this.connecting = markRaw(stop);
      this.problem = null;
      this.restarted = false;
      let tablet: Tablet | null = null;
      try {
        tablet = await (await this.connector()).connect((phase) => (this.phase = phase), stop.signal);
        this.phase = null;
        const bytes = tablet && await arrangementOf(tablet);
        if (stop.signal.aborted || !tablet) return;
        if (!bytes) {
          this.problem = "noArrangement";
          return;
        }
        this.keep(tablet);
        tablet = null;
        this.$emit("read", bytes);
      } catch (error) {
        this.problem = error instanceof ConnectionError ? error.problem : "protocol";
      } finally {
        void tablet?.close();
        this.connecting = null;
        this.phase = null;
        void this.keepFocus();
      }
    },
    keep(tablet: Tablet): void {
      this.tablet = markRaw(tablet);
      this.model = tablet.info.model;
      void tablet.disconnected.then(() => {
        if (this.tablet === tablet) this.tablet = null;
      });
    },
    async close(andRestart: boolean): Promise<void> {
      const tablet = this.tablet;
      if (!tablet) return;
      this.tablet = null;
      try {
        if (andRestart) await restart(tablet);
        this.restarted = andRestart;
      } catch (error) {
        this.problem = error instanceof ConnectionError ? error.problem : "protocol";
      }
      void tablet.close();
      void this.keepFocus();
    },
    /** The button that was pressed gives way to another one. */
    async keepFocus(): Promise<void> {
      await this.$nextTick();
      if (document.activeElement === document.body) (this.$el as HTMLElement).querySelector<HTMLElement>("button:enabled")?.focus({ preventScroll: true });
    },
  },
});
</script>

<template>
  <div class="mb-4" data-testid="cable">
    <p v-if="!connector" class="text-sm text-on-surface-variant">{{ $t.layout.cableUnsupported }}</p>
    <template v-else>
      <div class="flex flex-wrap items-center gap-2">
        <button v-if="connecting" type="button" class="btn-outlined" data-testid="cable-cancel" @click="connecting.abort()">{{ $t.install.cancel }}</button>
        <template v-else-if="tablet">
          <button type="button" class="btn-tonal" data-testid="cable-restart" @click="close(true)"><AppIcon name="restart_alt" />{{ $t.layout.cableRestart }}</button>
          <button type="button" class="btn-outlined" data-testid="cable-leave" @click="close(false)">{{ $t.layout.cableLeave }}</button>
        </template>
        <button v-else type="button" class="btn-tonal" :disabled="disabled" data-testid="cable-read" @click="read"><AppIcon name="usb" />{{ $t.layout.cableRead }}</button>
      </div>
      <p class="mt-2 text-sm text-on-surface-variant" role="status">{{ message }}</p>
      <p v-if="!message" class="text-sm text-on-surface-variant">{{ $t.layout.cableHint }}</p>
      <AdviceBox v-if="advice" class="mt-2" :advice="advice" />
    </template>
  </div>
</template>
