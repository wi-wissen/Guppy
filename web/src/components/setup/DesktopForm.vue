<script lang="ts">
import { defineComponent, type PropType } from "vue";
import { ACCENT_COLOURS, type AccentName, type Desktop, readDesktop, withScheme, writeDesktop } from "../../config/topics";
import AppIcon from "../AppIcon.vue";
import TextField from "./TextField.vue";

/** Bookmarks, colours and the school's picture. */
export default defineComponent({
  name: "DesktopForm",
  components: { AppIcon, TextField },
  props: {
    bytes: { type: Object as PropType<Uint8Array | null>, default: null },
    /** The name of the picture that is loaded, "" without one. */
    picture: { type: String, default: "" },
  },
  emits: {
    change: (bytes: Uint8Array | null) => bytes === null || bytes.length > 0,
    picture: (file: File | null) => file === null || file.size >= 0,
  },
  data() {
    return {
      styles: ["", "light", "dark"] as const, accents: ["", ...Object.keys(ACCENT_COLOURS)] as ("" | AccentName)[],
      model: readDesktop(this.bytes) as Desktop, sent: null as Uint8Array | null,
    };
  },
  watch: {
    bytes(now: Uint8Array | null): void {
      if (now !== this.sent) this.model = readDesktop(now);
    },
  },
  methods: {
    colour: (name: AccentName): string => ACCENT_COLOURS[name],
    send(): void {
      this.sent = writeDesktop(this.model, this.bytes);
      this.$emit("change", this.sent);
    },
    async add(): Promise<void> {
      this.model.bookmarks.push({ title: "", url: "" });
      await this.$nextTick();
      document.getElementById(`title-${this.model.bookmarks.length - 1}`)?.focus();
    },
    remove(index: number): void {
      this.model.bookmarks.splice(index, 1);
      this.send();
    },
    tidy(mark: { url: string }): void {
      mark.url = withScheme(mark.url);
      this.send();
    },
    choosePicture(event: Event): void {
      const input = event.target as HTMLInputElement;
      const file = input.files?.[0];
      input.value = "";
      if (!file) return;
      this.model.wallpaper = file.name;
      this.$emit("picture", file);
      this.send();
    },
    removePicture(): void {
      this.model.wallpaper = "";
      this.$emit("picture", null);
      this.send();
    },
  },
});
</script>

<template>
  <div class="grid gap-6">
    <div>
      <h4 class="mb-1 font-semibold">{{ $t.desktop.bookmarks }}</h4>
      <p class="mb-3 text-sm text-on-surface-variant">{{ $t.desktop.bookmarksText }}</p>
      <ul class="grid gap-3">
        <li v-for="(mark, index) in model.bookmarks" :key="index" class="grid gap-3 rounded-2xl bg-surface p-4 sm:grid-cols-[1fr_1.5fr_auto]" data-testid="bookmark">
          <TextField :id="`title-${index}`" v-model="mark.title" :label="$t.desktop.title" @input="send" />
          <TextField :id="`url-${index}`" v-model="mark.url" type="url" :label="$t.desktop.address" placeholder="https://" @input="send" @change="tidy(mark)" />
          <button type="button" class="grid size-12 cursor-pointer place-items-center self-end rounded-full hover:bg-surface-high" :aria-label="$t.desktop.remove(mark.title)" @click="remove(index)"><AppIcon name="delete" /></button>
        </li>
      </ul>
      <button type="button" class="btn-tonal mt-3" data-testid="add-bookmark" @click="add">{{ $t.desktop.add }}</button>
    </div>

    <div>
      <h4 class="mb-1 font-semibold">{{ $t.desktop.picture }}</h4>
      <p class="mb-3 text-sm text-on-surface-variant">{{ $t.desktop.pictureText }}</p>
      <div class="flex flex-wrap items-center gap-3">
        <label class="btn-tonal has-focus-visible:outline-3 has-focus-visible:outline-primary">
          <AppIcon name="image" />{{ model.wallpaper && picture ? picture : $t.desktop.choosePicture }}
          <input type="file" accept=".jpg,.jpeg,.png" class="sr-only" data-testid="wallpaper" @change="choosePicture">
        </label>
        <button v-if="model.wallpaper" type="button" class="btn-outlined" @click="removePicture">{{ $t.desktop.removePicture }}</button>
      </div>
    </div>

    <div class="grid gap-3 sm:grid-cols-2">
      <div>
        <label for="style" class="mb-1 block text-sm font-semibold">{{ $t.desktop.style }}</label>
        <select id="style" v-model="model.style" class="field" @change="send">
          <option v-for="it in styles" :key="it" :value="it" class="bg-surface-low">{{ $t.desktop.styles[it || "standard"] }}</option>
        </select>
      </div>
      <div>
        <label for="accent" class="mb-1 block text-sm font-semibold">{{ $t.desktop.accent }}</label>
        <div class="flex items-center gap-3">
          <select id="accent" v-model="model.accent" class="field" @change="send">
            <option v-for="it in accents" :key="it" :value="it" class="bg-surface-low">{{ $t.desktop.accents[it || "standard"] }}</option>
          </select>
          <svg v-if="model.accent" class="size-8 shrink-0" viewBox="0 0 2 2" aria-hidden="true"><circle cx="1" cy="1" r="1" :fill="colour(model.accent)" /></svg>
        </div>
      </div>
    </div>
  </div>
</template>
