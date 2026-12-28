<script lang="ts">
import { defineComponent } from "vue";
import type { IconName } from "../assets/icons";
import mark from "../assets/mark-dark.svg";
import AppIcon from "../components/AppIcon.vue";
import SiteFooter from "../components/SiteFooter.vue";
import SiteHeader from "../components/SiteHeader.vue";

export default defineComponent({
  name: "HomePage",
  components: { AppIcon, SiteFooter, SiteHeader },
  data: () => ({ mark }),
  computed: {
    highlights(): { icon: IconName; title: string; text: string }[] {
      return this.$t.home.highlights.map(([icon, title, text]) => ({ icon: icon as IconName, title: title!, text: text! }));
    },
    lists(): { title: string; items: string[]; icon: IconName; tone: string }[] {
      const t = this.$t.home;
      return [
        { title: t.gone, items: t.goneList, icon: "delete", tone: "bg-primary-container text-on-primary-container" },
        { title: t.stays, items: t.staysList, icon: "check", tone: "bg-success-container text-on-success-container" },
      ];
    },
  },
});
</script>

<template>
  <div class="on-navy bg-navy text-light">
    <SiteHeader page="home" />
  </div>

  <main id="main">
    <div class="on-navy bg-navy text-light">
      <div class="wrap-page grid items-center gap-10 pt-8 pb-16 md:grid-cols-[1.25fr_1fr] md:pt-14 md:pb-24">
        <div>
          <h1 class="mb-6 text-5xl font-extrabold tracking-tight sm:text-6xl lg:text-7xl">
            {{ $t.home.title[0] }}<br>{{ $t.home.title[1] }}<em class="text-amber not-italic">{{ $t.home.title[2] }}</em>{{ $t.home.title[3] }}
          </h1>
          <p class="mb-8 max-w-xl text-xl text-mist">{{ $t.home.lead }}</p>
          <div class="flex flex-wrap gap-3">
            <a href="install/" class="btn-filled"><AppIcon name="usb" />{{ $t.common.install }}</a>
            <a href="install/?demo" class="btn border border-mist"><AppIcon name="play_arrow" />{{ $t.common.demo }}</a>
          </div>
          <p class="mt-6 flex max-w-xl items-start gap-2 text-sm text-mist"><AppIcon name="science" class="size-5" />{{ $t.home.preview }}</p>
        </div>
        <!-- A tablet with the mark, drawn with plain boxes -->
        <div class="mx-auto w-full max-w-md rounded-[2.5rem] border-4 border-white/15 bg-white/5 p-3" aria-hidden="true">
          <div class="grid aspect-4/3 place-items-center rounded-[1.75rem] bg-linear-to-br from-white/20 to-white/5">
            <img :src="mark" alt="" width="200" height="200" class="w-1/2">
          </div>
        </div>
      </div>
    </div>

    <ul class="wrap-page -mt-10 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
      <li v-for="it in highlights" :key="it.title" class="card">
        <span class="mb-4 grid size-12 place-items-center rounded-2xl bg-primary-container text-on-primary-container"><AppIcon :name="it.icon" /></span>
        <h2 class="mb-1 text-lg">{{ it.title }}</h2>
        <p class="text-on-surface-variant">{{ it.text }}</p>
      </li>
    </ul>

    <section class="wrap-page mt-20">
      <h2 class="mb-3 text-3xl sm:text-4xl">{{ $t.home.resetTitle }}</h2>
      <p class="mb-8 max-w-3xl text-lg text-on-surface-variant">{{ $t.home.resetLead }}</p>
      <div class="grid gap-4 md:grid-cols-2">
        <div v-for="list in lists" :key="list.title" class="card">
          <h3 class="mb-4 text-xl">{{ list.title }}</h3>
          <ul class="grid gap-3">
            <li v-for="item in list.items" :key="item" class="flex items-start gap-3">
              <span class="grid size-7 shrink-0 place-items-center rounded-full" :class="list.tone"><AppIcon :name="list.icon" class="size-4" /></span>{{ item }}
            </li>
          </ul>
        </div>
      </div>
    </section>

    <section class="wrap-page mt-20">
      <h2 class="mb-8 text-3xl sm:text-4xl">{{ $t.home.howTitle }}</h2>
      <ol class="grid gap-4 md:grid-cols-3">
        <li v-for="([title, text], index) in $t.home.how" :key="title" class="card">
          <span class="mb-4 grid size-10 place-items-center rounded-full bg-brand text-lg font-bold text-on-brand">{{ index + 1 }}</span>
          <h3 class="mb-1 text-lg">{{ title }}</h3>
          <p class="text-on-surface-variant">{{ text }}</p>
        </li>
      </ol>
      <div class="mt-6 flex flex-wrap items-center gap-3">
        <a href="install/" class="btn-filled">{{ $t.common.install }}<AppIcon name="arrow_forward" /></a>
        <a href="install/?demo" class="btn-tonal">{{ $t.common.demo }}</a>
        <a href="start-screen/" class="btn-tonal">{{ $t.layout.pageTitle }}</a>
      </div>
      <p class="mt-5">{{ $t.home.guides }} <a class="link" href="docs/cable/">{{ $t.home.guideOne }}</a> · <a class="link" href="docs/many/">{{ $t.home.guideMany }}</a> · <a class="link" href="docs/">{{ $t.home.guideAll }}</a></p>
    </section>

    <div class="wrap-page mt-20 grid gap-4 md:grid-cols-2">
      <section class="card">
        <h2 class="mb-4 text-2xl">{{ $t.home.needsTitle }}</h2>
        <ul class="grid gap-3">
          <li v-for="item in $t.home.needs" :key="item" class="flex items-start gap-3"><AppIcon name="check_circle" class="text-success" />{{ item }}</li>
        </ul>
      </section>
      <section class="card">
        <h2 class="mb-4 text-2xl">{{ $t.home.untriedTitle }}</h2>
        <ul class="grid gap-3">
          <li v-for="item in $t.home.untried" :key="item" class="flex items-start gap-3"><AppIcon name="build" class="text-on-surface-variant" />{{ item }}</li>
        </ul>
      </section>
      <section class="rounded-3xl bg-primary-container p-6 text-on-primary-container md:col-span-2">
        <h2 class="mb-2 text-2xl">{{ $t.home.familyTitle }}</h2>
        <p class="max-w-3xl">{{ $t.home.familyText }}</p>
      </section>
    </div>
  </main>
  <SiteFooter />
</template>
