<script lang="ts">
import { defineComponent, type PropType } from "vue";
import { newPairingKey, newSchoolKey } from "../../config/school-key";
import { readSchoolKey, readServer, type Server, writeSchoolKey, writeServer } from "../../config/topics";
import AppIcon from "../AppIcon.vue";
import TextField from "./TextField.vue";

/** A secret of the whole school: the key of the classroom, or the pairing key of the school server. */
export default defineComponent({
  name: "KeyForm",
  components: { AppIcon, TextField },
  props: {
    topic: { type: String as PropType<"classroom" | "server">, required: true },
    bytes: { type: Object as PropType<Uint8Array | null>, default: null },
  },
  emits: {
    change: (bytes: Uint8Array | null) => bytes === null || bytes.length > 0,
    /** A key that exists nowhere else yet. */
    made: () => true,
  },
  data() {
    return { model: { key: "", server: "" } as Server, sent: null as Uint8Array | null, fresh: false, failed: false };
  },
  watch: {
    bytes(now: Uint8Array | null): void {
      if (now !== this.sent) this.read();
    },
  },
  created() {
    this.read();
  },
  methods: {
    read(): void {
      this.model = this.topic === "server" ? readServer(this.bytes) : { key: readSchoolKey(this.bytes), server: "" };
      this.fresh = false;
    },
    send(): void {
      this.sent = this.topic === "server" ? writeServer(this.model) : writeSchoolKey(this.model.key);
      this.$emit("change", this.sent);
    },
    async make(): Promise<void> {
      try {
        this.model.key = this.topic === "server" ? newPairingKey() : await newSchoolKey();
        this.failed = false;
      } catch {
        // An older browser without Ed25519.
        this.failed = true;
        return;
      }
      this.fresh = true;
      this.send();
      this.$emit("made");
    },
    removeKey(): void {
      this.model = { key: "", server: "" };
      this.fresh = false;
      this.send();
    },
  },
});
</script>

<template>
  <div class="grid gap-4">
    <p class="text-on-surface-variant">{{ $t.keys[topic].text }}</p>
    <div v-if="model.key" class="rounded-2xl p-4" :class="fresh ? 'bg-primary-container text-on-primary-container' : 'bg-surface'" role="status" data-testid="key">
      <p class="flex items-center gap-2 font-semibold"><AppIcon name="key" />{{ fresh ? $t.keys.fresh : $t.keys.there }}</p>
      <p class="mt-1">{{ fresh ? $t.keys.freshText : $t.keys.thereText }}</p>
    </div>
    <TextField
      v-if="topic === 'server'" id="server-name" v-model="model.server" :label="$t.keys.serverName" :hint="$t.keys.serverNameText" placeholder="r12-01" @input="send"
    />
    <div class="flex flex-wrap gap-3">
      <button v-if="!model.key" type="button" class="btn-tonal" data-testid="make-key" @click="make"><AppIcon name="key" />{{ $t.keys.make }}</button>
      <button v-else type="button" class="btn-outlined" @click="removeKey"><AppIcon name="delete" />{{ $t.keys.remove }}</button>
    </div>
    <p v-if="!model.key" class="text-sm text-on-surface-variant">{{ $t.keys.haveOne(topic === "server" ? "server.json" : "classroom.json") }}</p>
    <p v-if="failed" class="text-error" role="alert">{{ $t.keys.failed }}</p>
  </div>
</template>
