<script lang="ts">
import { defineComponent, type PropType } from "vue";
import mark from "../assets/mark-dark.svg";
import { type Language, rememberLanguage } from "../i18n";

export type PageName = "home" | "docs" | "install" | "start-screen" | "websites";

/** The app bar, always on navy as on the site of Goldfish OS. */
export default defineComponent({
  name: "SiteHeader",
  props: {
    page: { type: String as PropType<PageName>, required: true },
    /** Where the page lies, if not in a folder of its name. */
    path: { type: String, default: "" },
  },
  data: () => ({ mark }),
  computed: {
    folder(): string {
      return this.path || (this.page === "home" ? "" : `${this.page}/`);
    },
    /** The way from this page to the start page of its language. */
    home(): string {
      return "../".repeat(this.folder.split("/").length - 1) || "./";
    },
    languages(): { code: Language; name: string; href: string }[] {
      const root = `${this.home}${this.$lang === "de" ? "../" : ""}`;
      const page = this.folder;
      return [
        { code: "en", name: "English", href: `${root}${page}` || "./" },
        { code: "de", name: "Deutsch", href: `${root}de/${page}` },
      ];
    },
  },
  methods: { rememberLanguage },
});
</script>

<template>
  <a href="#main" class="absolute -top-20 left-4 z-10 rounded-lg bg-amber px-4 py-2 font-semibold text-navy focus:top-4">{{ $t.common.skip }}</a>
  <header class="wrap-page flex items-center justify-between gap-2 py-4">
    <a :href="home" class="flex items-center gap-2 text-xl font-bold no-underline sm:text-2xl" :aria-label="$t.common.home">
      <img :src="mark" alt="" width="44" height="44" class="size-9 sm:size-11">Guppy
    </a>
    <div class="flex items-center gap-1 sm:gap-4">
      <nav class="flex" :aria-label="$t.common.mainNavigation">
        <a :href="`${home}docs/`" class="rounded-full px-2 py-2 font-semibold text-mist max-sm:text-sm sm:px-3 no-underline hover:bg-white/10 hover:text-light" :aria-current="page === 'docs' ? 'page' : undefined">
          <span class="max-sm:hidden">{{ $t.common.docs }}</span><span class="sm:hidden">{{ $t.common.docsShort }}</span>
        </a>
        <a v-if="page !== 'install'" :href="`${home}install/`" class="rounded-full px-2 py-2 font-semibold text-mist max-sm:text-sm sm:px-3 no-underline hover:bg-white/10 hover:text-light">
          <span class="max-sm:hidden">{{ $t.common.install }}</span><span class="sm:hidden">{{ $t.common.installShort }}</span>
        </a>
      </nav>
      <nav class="flex rounded-full bg-white/10 p-1" :aria-label="$t.common.language">
        <a
          v-for="it in languages" :key="it.code" :href="it.href" :hreflang="it.code" :lang="it.code"
          :aria-current="it.code === $lang ? 'page' : undefined"
          class="rounded-full px-2 py-1 text-sm font-semibold no-underline sm:px-3"
          :class="it.code === $lang ? 'bg-light text-navy' : 'hover:bg-white/10'"
          @click="rememberLanguage(it.code)"
        ><span class="max-sm:sr-only">{{ it.name }}</span><span class="uppercase sm:hidden" aria-hidden="true">{{ it.code }}</span></a>
      </nav>
    </div>
  </header>
</template>
