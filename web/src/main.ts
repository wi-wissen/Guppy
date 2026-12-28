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
  app.mount("#app");
}
