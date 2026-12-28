<script lang="ts">
import { defineComponent, type PropType } from "vue";
import type { FreeApp } from "../../config/fdroid";
import { ON_REQUEST, STANDARD_APPS } from "../../config/checks";
import { type Apps, newApp, type OwnApp, packageFrom, readApps, REQUEST_IDS, STANDARD_IDS, withScheme, writeApps } from "../../config/topics";
import AppIcon from "../AppIcon.vue";
import AppSearch from "./AppSearch.vue";
import TextField from "./TextField.vue";
import TickBox from "./TickBox.vue";

/** Those that Guppy knows. The ones on request stand at the end and have no tick at first. */
const KNOWN = { ...STANDARD_APPS, ...ON_REQUEST };

/** The apps: the standard list with ticks, and apps of the school on top. */
export default defineComponent({
  name: "AppsForm",
  components: { AppIcon, AppSearch, TextField, TickBox },
  props: { bytes: { type: Object as PropType<Uint8Array | null>, default: null } },
  emits: { change: (bytes: Uint8Array | null) => bytes === null || bytes.length > 0 },
  data() {
    return { ids: [...STANDARD_IDS, ...REQUEST_IDS], sources: ["fdroid", "address", "server"] as const, model: readApps(this.bytes) as Apps, sent: null as Uint8Array | null, names: {} as Record<string, string> };
  },
  computed: {
    /** What the tablets get already, so that nobody adds it twice. */
    chosen(): string[] {
      return [...this.model.own.map((it) => it.package), ...(this.model.whole ? [] : this.ids.filter(this.isTicked).map((it) => KNOWN[it]!))];
    },
  },
  watch: {
    bytes(now: Uint8Array | null): void {
      if (now !== this.sent) this.model = readApps(now);
    },
  },
  methods: {
    send(): void {
      this.sent = writeApps(this.model, this.bytes);
      this.$emit("change", this.sent);
    },
    isTicked(id: string): boolean {
      return REQUEST_IDS.includes(id) ? this.model.extra.includes(id) : !this.model.removed.includes(id);
    },
    tick(id: string, wanted: boolean): void {
      const now = (it: string) => (it === id ? wanted : this.isTicked(it));
      const [removed, extra] = [STANDARD_IDS.filter((it) => !now(it)), REQUEST_IDS.filter(now)];
      Object.assign(this.model, { removed, extra });
      this.send();
    },
    tidy(app: OwnApp): void {
      app.package = packageFrom(app.package);
      app.address = withScheme(app.address);
      this.send();
    },
    /** Another app than the one the signature was for. */
    renamed(app: OwnApp): void {
      if (app.from === "fdroid") app.signer = "";
      this.send();
    },
    choose(app: FreeApp): void {
      const standard = this.model.whole ? undefined : this.ids.find((it) => KNOWN[it] === app.package);
      this.names[app.package] = app.name;
      if (standard) return this.tick(standard, true);
      this.model.own.push({ ...newApp(), package: app.package, signer: app.signer });
      this.send();
    },
    async add(): Promise<void> {
      this.model.own.push(newApp());
      await this.$nextTick();
      document.getElementById(`app-${this.model.own.length - 1}`)?.focus();
    },
    remove(index: number): void {
      this.model.own.splice(index, 1);
      this.send();
    },
    useStandard(): void {
      this.model.whole = false;
      this.send();
    },
  },
});
</script>

<template>
  <div class="grid gap-5">
    <div v-if="model.whole" class="flex flex-wrap items-center gap-3 rounded-2xl bg-surface p-4">
      <p class="grow basis-60">{{ $t.apps.whole }}</p>
      <button type="button" class="btn-tonal" @click="useStandard">{{ $t.apps.useStandard }}</button>
    </div>
    <div v-else>
      <p class="mb-2 text-on-surface-variant">{{ $t.apps.standardText }}</p>
      <ul class="grid gap-x-4 sm:grid-cols-2">
        <li v-for="id in ids" :key="id">
          <TickBox
            :model-value="isTicked(id)" :label="$t.apps.standard[id]?.[0] ?? id" :text="$t.apps.standard[id]?.[1]"
            :data-testid="`standard-${id}`" @update:model-value="tick(id, $event)"
          />
        </li>
      </ul>
    </div>

    <div>
      <h4 class="mb-1 font-semibold">{{ $t.apps.own }}</h4>
      <p class="mb-3 text-sm text-on-surface-variant">{{ $t.apps.ownText }}</p>
      <AppSearch class="mb-3" :chosen="chosen" @choose="choose" />
      <ul class="grid gap-3">
        <li v-for="(app, index) in model.own" :key="index" class="grid gap-3 rounded-2xl bg-surface p-4 sm:grid-cols-[1fr_1fr_auto]" data-testid="own-app">
          <TextField :id="`app-${index}`" v-model="app.package" :label="$t.apps.id" :hint="names[app.package]" placeholder="org.example.app" @input="renamed(app)" @change="tidy(app)" />
          <div>
            <label :for="`source-${index}`" class="mb-1 block text-sm font-semibold">{{ $t.apps.source }}</label>
            <select :id="`source-${index}`" v-model="app.from" class="field" @change="send">
              <option v-for="it in sources" :key="it" :value="it" class="bg-surface-low">{{ $t.apps.sources[it] }}</option>
            </select>
          </div>
          <button type="button" class="grid size-12 cursor-pointer place-items-center self-end rounded-full hover:bg-surface-high" :aria-label="$t.apps.remove(app.package)" @click="remove(index)"><AppIcon name="delete" /></button>
          <template v-if="app.from !== 'fdroid'">
            <TextField v-if="app.from === 'address'" :id="`address-${index}`" v-model="app.address" type="url" class="sm:col-span-3" :label="$t.apps.address" placeholder="https://…/app.apk" @input="send" @change="tidy(app)" />
            <TextField :id="`signer-${index}`" v-model="app.signer" class="sm:col-span-3" :label="$t.apps.signer" :hint="$t.apps.signerText" @input="send" />
          </template>
        </li>
      </ul>
      <button type="button" class="btn-tonal mt-3" data-testid="add-app" @click="add">{{ $t.apps.add }}</button>
    </div>
    <TickBox v-model="model.themed" :label="$t.apps.themed" :text="$t.apps.themedText" data-testid="themed" @update:model-value="send" />
  </div>
</template>
