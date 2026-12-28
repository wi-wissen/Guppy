<script lang="ts">
import { defineComponent } from "vue";
import { type Way, WAY_TEXTS, WAYS, type WayTexts } from "../../installer/ways";
import AppIcon from "../AppIcon.vue";

/** The choice at the start: two buttons, and what each way can do. */
export default defineComponent({
  name: "WayChoice",
  components: { AppIcon },
  props: {
    /** The way to the page "Set up a tablet", from another page. */
    base: { type: String, default: "" },
  },
  emits: { choose: (way: Way) => WAYS.includes(way) },
  data: () => ({ ways: WAYS }),
  computed: {
    texts(): WayTexts {
      return WAY_TEXTS[this.$lang];
    },
  },
  methods: {
    /** On the page itself the form only appears. In a new tab, and from another page, it is an ordinary link. */
    choose(event: MouseEvent, way: Way): void {
      if (this.base || event.ctrlKey || event.metaKey || event.shiftKey || event.button) return;
      event.preventDefault();
      this.$emit("choose", way);
    },
  },
});
</script>

<template>
  <div class="grid gap-4" data-testid="ways">
    <div class="grid gap-4 sm:grid-cols-2">
      <a
        v-for="way in ways" :key="way" :href="`${base}?${way}`" :data-testid="`way-${way}`"
        class="flex items-center gap-4 rounded-3xl p-5 no-underline transition-[filter] duration-150 hover:brightness-95 active:brightness-90 sm:p-6"
        :class="way === 'qr' ? 'bg-brand text-on-brand' : 'bg-primary-container text-on-primary-container'" @click="choose($event, way)"
      >
        <AppIcon :name="way === 'qr' ? 'qr_code' : 'usb'" class="size-12 shrink-0" />
        <span class="grow"><strong class="block text-2xl leading-tight">{{ texts.title[way] }}</strong><span class="mt-1 block">{{ texts.text[way] }}</span></span>
        <AppIcon name="arrow_forward" class="shrink-0" />
      </a>
    </div>
    <div class="card grid gap-x-4 gap-y-6 sm:grid-cols-2" data-testid="ways-list">
      <div>
        <h2 class="mb-3 text-lg">{{ texts.both }}</h2>
        <ul class="grid gap-1.5">
          <li v-for="it in texts.bothList" :key="it" class="flex items-start gap-2"><AppIcon name="check" class="text-success" />{{ it }}</li>
        </ul>
      </div>
      <div class="flex flex-col">
        <h2 class="mb-3 text-lg">{{ texts.more }}</h2>
        <ul class="grid gap-1.5">
          <li v-for="[it, orElse] in texts.moreList" :key="it" class="flex items-start gap-2">
            <AppIcon name="check" class="text-primary" /><span>{{ it }} <span v-if="orElse" class="text-sm text-on-surface-variant">({{ orElse }})</span></span>
          </li>
        </ul>
        <p class="mt-3 text-sm text-on-surface-variant">{{ texts.later }}</p>
      </div>
    </div>
  </div>
</template>
