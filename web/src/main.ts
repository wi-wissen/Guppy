import { createApp, defineAsyncComponent } from "vue";
import { installTexts, pageLanguage, prefersGerman } from "./i18n";
import HomePage from "./pages/HomePage.vue";
import "./style.css";

const language = pageLanguage();
const isHome = document.body.dataset.page === "home";

if (language === "en" && isHome && prefersGerman()) {
  location.replace(`de/${location.hash}`);
} else {
  // The installer brings the whole ADB library: loaded only where it is needed.
  const app = createApp(isHome ? HomePage : defineAsyncComponent(() => import("./pages/InstallPage.vue")));
  installTexts(app, language);
  app.mount("#app");
}
