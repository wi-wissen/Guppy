<script lang="ts">
import { defineAsyncComponent, defineComponent, type PropType } from "vue";
import AppIcon from "../components/AppIcon.vue";
import ConceptNote from "../components/ConceptNote.vue";
import FileReference from "../components/docs/FileReference.vue";
import RichText from "../components/docs/RichText.vue";
import WayChoice from "../components/install/WayChoice.vue";
import SiteFooter from "../components/SiteFooter.vue";
import SiteHeader from "../components/SiteHeader.vue";
import { type Block, type Docs, GROUPS, type Group, type Page, type Slug, SLUGS } from "../docs/pages";
import { pictures } from "../docs/pictures";

/** A page of the documentation, or their list. */
export default defineComponent({
  name: "DocsPage",
  components: { AppIcon, ConceptNote, FileReference, RichText, SiteFooter, SiteHeader, WayChoice, TopicEditor: defineAsyncComponent(() => import("../components/docs/TopicEditor.vue")) },
  props: {
    docs: { type: Object as PropType<Docs>, required: true },
    /** "" is the list of all pages. */
    slug: { type: String as PropType<Slug | "">, required: true },
  },
  data: () => ({ groups: Object.keys(GROUPS) as Group[], pictures }),
  computed: {
    page(): Page | null {
      return this.slug ? this.docs.pages[this.slug] : null;
    },
    next(): Slug | null {
      return this.slug ? SLUGS[SLUGS.indexOf(this.slug) + 1] ?? null : null;
    },
    hasPictures(): boolean {
      return this.$lang !== "de" && (this.page?.blocks ?? []).some((it) => "picture" in it);
    },
  },
  methods: {
    pagesOf: (group: Group): readonly Slug[] => GROUPS[group],
    /** From the list one folder down, from a page to its neighbour. */
    href(slug: Slug): string {
      return this.slug ? `../${slug}/` : `${slug}/`;
    },
    kind: (block: Block): string => Object.keys(block).find((it) => it !== "alt" && it !== "to" && it !== "keys")!,
  },
});
</script>

<template>
  <div class="on-navy bg-navy text-light">
    <SiteHeader page="docs" :path="slug ? `docs/${slug}/` : 'docs/'" />
  </div>

  <main id="main">
    <div class="on-navy bg-navy text-light">
      <div class="wrap-page pt-4 pb-10">
        <h1 class="mb-2 text-4xl font-extrabold sm:text-5xl">{{ page?.title ?? docs.title }} <code v-if="page?.file" class="ml-1 text-xl font-semibold whitespace-nowrap text-mist sm:text-2xl">{{ page.file }}</code></h1>
        <p class="max-w-3xl text-lg text-mist">{{ page?.lead ?? docs.lead }}</p>
        <ConceptNote v-if="!page" class="mt-4" />
      </div>
    </div>

    <div v-if="!page" class="wrap-page mt-6 grid gap-8">
      <section v-for="group in groups" :key="group">
        <h2 class="mb-3 text-2xl">{{ docs.groups[group] }}</h2>
        <ul class="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          <li v-for="it in pagesOf(group)" :key="it">
            <a :href="href(it)" class="card block h-full no-underline hover:bg-surface-high"><span class="block text-lg font-semibold text-primary">{{ docs.pages[it].title }} <code v-if="docs.pages[it].file" class="text-sm font-normal text-on-surface-variant">{{ docs.pages[it].file }}</code></span><span class="text-on-surface-variant">{{ docs.pages[it].lead }}</span></a>
          </li>
        </ul>
      </section>
    </div>

    <div v-else class="wrap-page mt-6 grid grid-cols-1 items-start gap-6 lg:grid-cols-[15rem_1fr]">
      <details class="card lg:sticky lg:top-4 lg:hidden">
        <summary class="cursor-pointer font-semibold">{{ docs.words.contents }}</summary>
        <nav class="mt-3" :aria-label="docs.words.contents">
          <template v-for="group in groups" :key="group">
            <p class="mt-3 text-sm font-semibold text-on-surface-variant">{{ docs.groups[group] }}</p>
            <a v-for="it in pagesOf(group)" :key="it" :href="href(it)" class="block rounded-lg px-2 py-2 no-underline hover:bg-surface-high" :aria-current="it === slug ? 'page' : undefined" :class="{ 'bg-primary-container font-semibold text-on-primary-container': it === slug }">{{ docs.pages[it].title }}<code v-if="docs.pages[it].file" class="block text-xs font-normal">{{ docs.pages[it].file }}</code></a>
          </template>
        </nav>
      </details>
      <nav class="sticky top-4 hidden max-h-[calc(100vh-2rem)] overflow-y-auto lg:block" :aria-label="docs.title">
        <template v-for="group in groups" :key="group">
          <p class="mt-4 px-3 text-sm font-semibold text-on-surface-variant first:mt-0">{{ docs.groups[group] }}</p>
          <a v-for="it in pagesOf(group)" :key="it" :href="href(it)" class="block rounded-full px-3 py-1.5 no-underline hover:bg-surface-high" :aria-current="it === slug ? 'page' : undefined" :class="{ 'bg-primary-container font-semibold text-on-primary-container': it === slug }">{{ docs.pages[it].title }}<code v-if="docs.pages[it].file" class="block text-xs font-normal">{{ docs.pages[it].file }}</code></a>
        </template>
      </nav>

      <article class="grid min-w-0 grid-cols-1 gap-4">
        <template v-for="(block, index) in page.blocks" :key="index">
          <h2 v-if="'h' in block" class="mt-4 text-2xl first:mt-0">{{ block.h }}</h2>
          <p v-else-if="'p' in block" class="max-w-3xl"><RichText :text="block.p" /></p>
          <ul v-else-if="'list' in block" class="grid max-w-3xl list-disc gap-1 pl-6"><li v-for="it in block.list" :key="it"><RichText :text="it" /></li></ul>
          <ol v-else-if="'steps' in block" class="grid max-w-3xl gap-3">
            <li v-for="(it, number) in block.steps" :key="it" class="flex gap-3">
              <span class="grid size-7 shrink-0 place-items-center rounded-full bg-brand text-sm font-bold text-on-brand" aria-hidden="true">{{ number + 1 }}</span><RichText :text="it" />
            </li>
          </ol>
          <p v-else-if="'note' in block" class="flex max-w-3xl items-start gap-3 rounded-2xl bg-primary-container p-4 text-on-primary-container"><AppIcon name="info" /><RichText :text="block.note" /></p>
          <img v-else-if="'picture' in block" :src="pictures[block.picture]" :alt="block.alt" loading="lazy" class="max-h-192 w-auto max-w-full justify-self-start rounded-2xl border border-outline-variant">
          <div v-else-if="'table' in block" class="overflow-x-auto rounded-2xl bg-surface-low" tabindex="0" role="group" :aria-label="block.table[0]!.join(', ')">
            <table class="w-full text-left text-sm">
              <thead><tr class="border-b border-outline-variant"><component :is="it ? 'th' : 'td'" v-for="it in block.table[0]" :key="it" :scope="it ? 'col' : undefined" class="px-4 py-3">{{ it }}</component></tr></thead>
              <tbody><tr v-for="row in block.table.slice(1)" :key="row[0]" class="border-b border-outline-variant align-top last:border-0"><td v-for="(it, cell) in row" :key="cell" class="px-4 py-3"><RichText :text="it" /></td></tr></tbody>
            </table>
          </div>
          <ul v-else-if="'cards' in block" class="grid gap-4 sm:grid-cols-2">
            <li v-for="card in block.cards" :key="card.title" class="card sm:last:odd:col-span-2">
              <h2 class="mb-2 flex items-center gap-2 text-lg"><AppIcon :name="card.icon" class="text-primary" />{{ card.title }}</h2>
              <p class="mb-3 text-on-surface-variant"><RichText :text="card.text" /></p>
              <ol class="grid list-decimal gap-1 pl-5"><li v-for="it in card.steps" :key="it"><RichText :text="it" /></li></ol>
            </li>
          </ul>
          <WayChoice v-else-if="'ways' in block" base="../../install/" />
          <p v-else-if="'go' in block"><a :href="`../..${block.to}`" class="btn-filled">{{ block.go }}<AppIcon name="arrow_forward" /></a></p>
          <section v-else-if="'editor' in block" class="mt-2">
            <h2 class="mb-1 text-2xl">{{ docs.words.editor }}</h2>
            <p class="mb-4 max-w-3xl text-on-surface-variant">{{ docs.words.editorText }}</p>
            <TopicEditor :topic="block.editor" />
          </section>
          <FileReference v-else :name="block.file" :keys="block.keys" :words="docs.words" />
        </template>
        <p v-if="hasPictures" class="text-sm text-on-surface-variant">{{ docs.words.pictures }}</p>
        <p v-if="next" class="mt-4 border-t border-outline-variant pt-5"><a class="link inline-flex items-center gap-2 text-lg font-semibold" :href="href(next)">{{ docs.words.next }} {{ docs.pages[next].title }}<AppIcon name="arrow_forward" class="size-5" /></a></p>
      </article>
    </div>
  </main>
  <SiteFooter />
</template>
