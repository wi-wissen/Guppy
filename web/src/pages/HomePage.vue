<script lang="ts">
import { defineComponent } from "vue";
import type { IconName } from "../assets/icons";
import AppIcon from "../components/AppIcon.vue";
import ConceptNote from "../components/ConceptNote.vue";
import LightBox from "../components/home/LightBox.vue";
import ScreenShot from "../components/home/ScreenShot.vue";
import ShotFigure from "../components/home/ShotFigure.vue";
import SiteFooter from "../components/SiteFooter.vue";
import SiteHeader from "../components/SiteHeader.vue";
import { HOME_PICTURES, type HomePicture } from "../home/names";

export default defineComponent({
  name: "HomePage",
  components: { AppIcon, ConceptNote, LightBox, ScreenShot, ShotFigure, SiteFooter, SiteHeader },
  data: () => ({ shots: HOME_PICTURES, all: Object.values(HOME_PICTURES).flat() }),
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
  methods: {
    enlarge(name: HomePicture): void {
      (this.$refs.lightbox as InstanceType<typeof LightBox>).open(name);
    },
    /** Rows of three, and two wider ones if there are five. On a phone pairs, and the last one alone is wide. */
    appSpan(index: number): string {
      const alone = index === HOME_PICTURES.apps.length - 1 && index % 2 === 0;
      return `${alone ? "col-span-2" : ""} ${index < 3 ? "lg:col-span-2" : "lg:col-span-3"}`;
    },
    appName: (name: string): string => ({ "app-brave": "Brave", "app-fossify": "Fossify", "app-localsend": "LocalSend", "app-honeydew": "Honeydew", "app-tooncraft": "ToonCraft" })[name]!,
  },
});
</script>

<template>
  <div class="on-navy bg-navy text-light">
    <SiteHeader page="home" />
  </div>

  <main id="main">
    <div class="on-navy bg-navy text-light">
      <div class="wrap-page grid items-center gap-10 pt-8 pb-16 md:grid-cols-2 md:pt-14 md:pb-24">
        <div>
          <h1 class="mb-6 text-5xl font-extrabold tracking-tight sm:text-6xl lg:text-7xl">
            {{ $t.home.title[0] }}<br>{{ $t.home.title[1] }}<em class="text-amber not-italic">{{ $t.home.title[2] }}</em>{{ $t.home.title[3] }}
          </h1>
          <p class="mb-8 max-w-xl text-xl text-mist">{{ $t.home.lead }}</p>
          <div class="flex flex-wrap gap-3">
            <a href="install/" class="btn-filled"><AppIcon name="tablet_android" />{{ $t.common.install }}</a>
            <a href="install/?demo" class="btn border border-mist"><AppIcon name="play_arrow" />{{ $t.common.demo }}</a>
          </div>
          <ConceptNote class="mt-6 text-sm" />
        </div>
        <div class="mx-auto w-full max-w-xl rounded-[1.75rem] bg-black p-2.5 ring-2 ring-white/20 sm:p-3.5">
          <ScreenShot :name="shots.hero[0]" :alt="$t.home.pictures.start.alt" sizes="(min-width: 72rem) 34rem, (min-width: 48rem) 48vw, calc(100vw - 3.25rem)" now class="block overflow-hidden rounded-2xl" />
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
      <h2 class="mb-3 text-3xl sm:text-4xl">{{ $t.home.tabletTitle }}</h2>
      <p class="mb-8 max-w-3xl text-lg text-on-surface-variant">{{ $t.home.tabletLead }}</p>
      <ShotFigure :name="shots.featured[0]" class="mx-auto max-w-4xl" sizes="(min-width: 60rem) 56rem, calc(100vw - 2rem)" @open="enlarge" />
      <!-- A strip to swipe. Part of the next picture shows that it goes on. -->
      <ul class="-mx-4 mt-8 flex snap-x scroll-px-4 gap-4 overflow-x-auto px-4 pb-4 sm:-mx-6 sm:scroll-px-6 sm:px-6" data-testid="strip">
        <li v-for="name in shots.tablet" :key="name" class="w-[80%] shrink-0 snap-start sm:w-[43%] lg:w-[29.5%]">
          <ShotFigure :name="name" sizes="(min-width: 64rem) 21rem, (min-width: 40rem) 43vw, 80vw" @open="enlarge" />
        </li>
      </ul>
    </section>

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
      <h2 class="mb-3 text-3xl sm:text-4xl">{{ $t.home.classroomTitle }}</h2>
      <p class="mb-8 max-w-3xl text-lg text-on-surface-variant">{{ $t.home.classroomLead }}</p>
      <div class="grid gap-x-4 gap-y-6 sm:grid-cols-2 lg:grid-cols-4">
        <ShotFigure
          v-for="(name, index) in shots.classroom" :key="name" :name="name" :class="{ 'sm:col-span-2 lg:col-span-4': index === 0 }"
          :sizes="index === 0 ? '(min-width: 72rem) 69rem, calc(100vw - 2rem)' : '(min-width: 72rem) 17rem, (min-width: 64rem) 23vw, (min-width: 40rem) 47vw, calc(100vw - 2rem)'" @open="enlarge"
        />
      </div>
      <p class="mt-5"><a class="link" href="docs/classroom/">{{ $t.home.classroomLink }}</a></p>
    </section>

    <section class="wrap-page mt-20">
      <h2 class="mb-3 text-3xl sm:text-4xl">{{ $t.home.appsTitle }}</h2>
      <p class="mb-8 max-w-3xl text-lg text-on-surface-variant">{{ $t.home.appsLead }}</p>
      <ul class="grid grid-cols-2 gap-x-4 gap-y-6 lg:grid-cols-6">
        <li v-for="(name, index) in shots.apps" :key="name" :class="appSpan(index)">
          <ShotFigure :name="name" :sizes="`(min-width: 64rem) ${index < 3 ? '23rem' : '34rem'}, ${appSpan(index).startsWith('col') ? 'calc(100vw - 2rem)' : '47vw'}`" @open="enlarge">
            <h3 class="text-lg text-on-surface">{{ appName(name) }}</h3>{{ $t.home.pictures[name].caption }}
          </ShotFigure>
        </li>
      </ul>
      <p class="mt-5"><a class="link" href="docs/apps/">{{ $t.home.appsLink }}</a></p>
      <p class="mt-2 text-sm text-on-surface-variant">{{ $t.home.appsCredit }} <a class="link" href="https://github.com/daijro/honeydew" target="_blank" rel="noopener noreferrer">© The Honeydew contributors</a>, GPL-3.0-or-later</p>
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
      <p class="mt-5">{{ $t.home.guides }} <a class="link" href="docs/cable/">{{ $t.home.guideOne }}</a> · <a class="link" href="docs/qr/">{{ $t.home.guideCode }}</a> · <a class="link" href="docs/many/">{{ $t.home.guideMany }}</a> · <a class="link" href="docs/">{{ $t.home.guideAll }}</a></p>
    </section>

    <div class="wrap-page mt-20 grid gap-4 md:grid-cols-2">
      <section class="card">
        <h2 class="mb-4 text-2xl">{{ $t.home.needsTitle }}</h2>
        <ul class="grid gap-3">
          <li v-for="item in $t.home.needs" :key="item" class="flex items-start gap-3"><AppIcon name="check_circle" class="text-success" />{{ item }}</li>
        </ul>
      </section>
      <section class="rounded-3xl bg-primary-container p-6 text-on-primary-container">
        <h2 class="mb-2 text-2xl">{{ $t.home.familyTitle }}</h2>
        <p class="max-w-3xl">{{ $t.home.familyText }}</p>
      </section>
    </div>
    <LightBox ref="lightbox" :names="all" />
  </main>
  <SiteFooter />
</template>
