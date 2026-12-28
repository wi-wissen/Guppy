<script lang="ts">
import { defineAsyncComponent, defineComponent, type PropType } from "vue";
import type { IconName } from "../../assets/icons";
import type { ConfigFileName } from "../../config/checks";
import type { Problem } from "../../config/json";
import { isChanged, isReadable, readApps, readDesktop, readServices, STANDARD_IDS, type Topic, TOPIC_FILES, TOPICS, writeApps } from "../../config/topics";
import AppIcon from "../AppIcon.vue";
import AppsForm from "./AppsForm.vue";
import DesktopForm from "./DesktopForm.vue";
import DrivesForm from "./DrivesForm.vue";
import KeyForm from "./KeyForm.vue";

const ICONS: Record<Topic, IconName> = {
  apps: "apps", desktop: "bookmark", layout: "home", netdrives: "folder_shared", classroom: "school", server: "dns",
};

/** Everything that already has a standard, one line each. A line opens its form in place. */
export default defineComponent({
  name: "TopicList",
  components: { AppIcon, AppsForm, DesktopForm, DrivesForm, KeyForm, StartScreenEditor: defineAsyncComponent(() => import("../layout/StartScreenEditor.vue")) },
  props: {
    files: { type: Object as PropType<ReadonlyMap<ConfigFileName, Uint8Array>>, required: true },
    picture: { type: String, default: "" },
    problems: { type: Array as PropType<Problem[]>, required: true },
    /** Those whose key was made on this page and is saved nowhere yet. */
    fresh: { type: Array as PropType<Topic[]>, required: true },
    /** There is something to save. */
    canSave: Boolean,
    disabled: Boolean,
  },
  emits: {
    save: () => true,
    change: (name: ConfigFileName, _bytes: Uint8Array | null) => name.length > 0,
    picture: (file: File | null) => file === null || file.size >= 0,
    made: (topic: Topic) => topic.length > 0,
  },
  data: () => ({ topics: TOPICS, open: null as Topic | null }),
  computed: {
    desktop(): Uint8Array | null {
      return this.bytes("desktop");
    },
  },
  methods: {
    icon: (topic: Topic): IconName => ICONS[topic],
    bytes(topic: Topic): Uint8Array | null {
      return this.files.get(TOPIC_FILES[topic]) ?? null;
    },
    readable(topic: Topic): boolean {
      return isReadable(TOPIC_FILES[topic], this.bytes(topic));
    },
    /** Those of android.json stand with the apps: the editor of the start screen takes no file with problems. */
    problemsOf(topic: Topic): Problem[] {
      return topic === "layout" ? [] : this.problems.filter((it) => it.file === TOPIC_FILES[topic]);
    },
    state(topic: Topic): "standard" | "changed" | "problem" {
      if (this.problemsOf(topic).length) return "problem";
      return isChanged(topic, this.bytes(topic)) ? "changed" : "standard";
    },
    label(topic: Topic): string {
      return this.$t.topics.states[this.state(topic)];
    },
    summary(topic: Topic): string {
      const bytes = this.bytes(topic);
      const t = this.$t.topics.summaries;
      if (topic === "apps") {
        const { whole, removed, extra, own } = readApps(bytes);
        return t.apps(whole ? 0 : STANDARD_IDS.length - removed.length + extra.length, own.length);
      }
      if (topic === "desktop") {
        const { bookmarks, wallpaper } = readDesktop(bytes);
        return t.desktop(bookmarks.length, wallpaper !== "");
      }
      if (topic === "netdrives") return readServices(bytes).map((it) => it.name).join(", ") || t.netdrives;
      return t[topic][isChanged(topic, bytes) ? 1 : 0]!;
    },
    change(topic: Topic, bytes: Uint8Array | null): void {
      this.$emit("change", TOPIC_FILES[topic], bytes);
    },
    /** The forms with a key have a button of their own for it. */
    canReset(topic: Topic): boolean {
      return this.state(topic) !== "standard" && (!this.readable(topic) || !["layout", "classroom", "server"].includes(topic));
    },
    reset(topic: Topic): void {
      const bytes = this.bytes(topic);
      if (topic === "desktop") this.$emit("picture", null);
      this.change(topic, topic === "apps" && this.readable(topic) ? writeApps({ whole: false, removed: [], extra: [], own: [], themed: false }, bytes) : null);
    },
    toggle(topic: Topic): void {
      this.open = this.open === topic ? null : topic;
    },
  },
});
</script>

<template>
  <section class="card" aria-labelledby="topics-title">
    <h2 id="topics-title" class="mb-1 text-xl">{{ $t.topics.title }}</h2>
    <p class="mb-3 text-on-surface-variant">{{ $t.topics.text }}</p>
    <ul>
      <li v-for="topic in topics" :key="topic" class="border-t border-outline-variant" :data-testid="`topic-${topic}`" :data-state="state(topic)">
        <h3>
          <button
            type="button" class="flex w-full cursor-pointer items-center gap-3 rounded-2xl px-1 py-3 text-left hover:bg-surface sm:px-3" :aria-expanded="open === topic"
            :aria-controls="`form-${topic}`" @click="toggle(topic)"
          >
            <AppIcon :name="icon(topic)" class="text-primary" />
            <span class="min-w-0 grow">{{ $t.topics.names[topic] }}<span class="block text-sm font-normal text-on-surface-variant">{{ summary(topic) }}</span></span>
            <span
              class="shrink-0 rounded-full px-3 py-1 text-sm font-semibold"
              :class="{ standard: 'bg-surface-high text-on-surface-variant', changed: 'bg-primary-container text-on-primary-container', problem: 'bg-error-container text-on-error-container' }[state(topic)]"
            >{{ label(topic) }}</span>
            <AppIcon name="arrow_forward" class="transition-transform" :class="open === topic ? '-rotate-90' : 'rotate-90'" />
          </button>
        </h3>
        <div v-if="open === topic" :id="`form-${topic}`" class="px-1 pt-1 pb-6 sm:px-3">
          <ul v-if="problemsOf(topic).length" class="mb-4 grid gap-1 rounded-2xl bg-error-container p-4 text-on-error-container" role="alert">
            <li v-for="(problem, index) in problemsOf(topic)" :key="index">{{ $lang === "de" ? problem.de : problem.en }}</li>
          </ul>
          <fieldset v-if="readable(topic)" :disabled="disabled" class="min-w-0">
            <legend class="sr-only">{{ $t.topics.names[topic] }}</legend>
            <AppsForm v-if="topic === 'apps'" :bytes="bytes(topic)" @change="change(topic, $event)" />
            <DesktopForm v-else-if="topic === 'desktop'" :bytes="bytes(topic)" :picture="picture" @change="change(topic, $event)" @picture="$emit('picture', $event)" />
            <DrivesForm v-else-if="topic === 'netdrives'" :bytes="bytes(topic)" @change="change(topic, $event)" />
            <StartScreenEditor v-else-if="topic === 'layout'" :android="bytes(topic)" :desktop="desktop" :disabled="disabled" @change="change(topic, $event)" />
            <KeyForm v-else :topic="topic" :bytes="bytes(topic)" :fresh="fresh.includes(topic)" @change="change(topic, $event)" @made="$emit('made', topic)" />
          </fieldset>
          <button v-if="canReset(topic)" type="button" class="btn-outlined mt-5" data-testid="to-standard" :disabled="disabled" @click="reset(topic)">
            <AppIcon name="restart_alt" />{{ $t.topics.reset }}
          </button>
        </div>
      </li>
    </ul>
    <div class="mt-2 flex flex-wrap items-center gap-x-4 gap-y-3 border-t border-outline-variant pt-5">
      <p class="grow basis-60 text-sm text-on-surface-variant">{{ $t.topics.saveText }}</p>
      <button type="button" class="btn-tonal" data-testid="save-all" :disabled="!canSave" @click="$emit('save')"><AppIcon name="download" />{{ $t.topics.save }}</button>
    </div>
  </section>
</template>
