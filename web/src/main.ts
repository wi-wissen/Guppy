import { createApp, defineAsyncComponent, h } from "vue";
import type { Slug } from "./docs/pages";
import { installTexts, pageLanguage, prefersGerman } from "./i18n";
import HomePage from "./pages/HomePage.vue";
import "./style.css";

const language = pageLanguage();
const isHome = document.body.dataset.page === "home";

if (language === "en" && isHome && prefersGerman()) {
  location.replace(`de/${location.hash}`);
} else {
  // The installer brings the whole ADB library: each page loads only what it needs.
  const app = createApp(
    isHome ? HomePage
      : document.body.dataset.page === "docs" ? defineAsyncComponent(async () => {
        const [{ default: DocsPage }, { default: docs }] = await Promise.all([
          import("./pages/DocsPage.vue"), language === "de" ? import("./docs/de") : import("./docs/en"),
        ]);
        return () => h(DocsPage, { docs, slug: (document.body.dataset.doc ?? "") as Slug | "" });
      })
      : document.body.dataset.page === "websites" ? defineAsyncComponent(() => import("./pages/WebsitesPage.vue"))
        : document.body.dataset.page === "start-screen" ? defineAsyncComponent(() => import("./pages/StartScreenPage.vue"))
          : defineAsyncComponent(() => import("./pages/InstallPage.vue")));
  installTexts(app, language);
  // The page asks for the font at once (vite.config.ts). On a very slow line it goes on without it.
  const font = document.fonts.load('1em "Google Sans Flex"').catch(() => []);
  void Promise.race([font, new Promise((resolve) => setTimeout(resolve, 1500))]).then(() => app.mount("#app"));
}
