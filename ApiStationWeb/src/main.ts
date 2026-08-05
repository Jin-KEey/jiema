import { createApp } from "vue";

import App from "./App.vue";
import { modalFocusDirective } from "./directives/modalFocus";
import { router } from "./router";
import { pinia } from "./stores/pinia";
import "./styles/main.css";

createApp(App)
  .use(pinia)
  .use(router)
  .directive("modal-focus", modalFocusDirective)
  .mount("#app");
