import type { App } from "vue";
import de from "./de";
import en, { type Texts } from "./en";

export type Language = "en" | "de";

/** The language of the page: each language has its own address. */
export const pageLanguage = (): Language => (document.documentElement.lang === "de" ? "de" : "en");

declare module "vue" {
  interface ComponentCustomProperties {
    $t: Texts;
    $lang: Language;
  }
}

export function installTexts(app: App, language: Language): void {
  app.config.globalProperties.$lang = language;
  app.config.globalProperties.$t = language === "de" ? de : en;
}

const KEY = "guppy-lang";

export function rememberLanguage(language: Language): void {
  try {
    localStorage.setItem(KEY, language);
  } catch {
    // Storage is switched off: the link still works.
  }
}

/** True for an English page that a visitor would rather read in German. German pages never forward. */
export function prefersGerman(): boolean {
  let choice: string | null = null;
  try {
    choice = localStorage.getItem(KEY);
  } catch {
    // As on a first visit.
  }
  return choice ? choice === "de" : /^de(-|$)/i.test(navigator.languages[0] ?? navigator.language);
}
