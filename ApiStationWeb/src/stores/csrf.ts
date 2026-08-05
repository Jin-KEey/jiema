import { defineStore } from "pinia";
import { computed, ref } from "vue";

import { fetchCsrfToken } from "@/api/auth";
import { clearCsrfToken, writeCsrfToken } from "@/api/csrf-vault";

export const useCsrfStore = defineStore("csrf", () => {
  const headerName = ref<string | null>(null);
  const token = ref<string | null>(null);
  const loading = ref(false);

  const ready = computed(() => Boolean(headerName.value && token.value));

  async function refresh(): Promise<void> {
    clear();
    loading.value = true;
    try {
      const response = await fetchCsrfToken();
      headerName.value = response.headerName;
      token.value = response.token;
      writeCsrfToken({
        headerName: response.headerName,
        token: response.token,
      });
    } finally {
      loading.value = false;
    }
  }

  async function ensure(): Promise<void> {
    if (!ready.value) {
      await refresh();
    }
  }

  function clear(): void {
    headerName.value = null;
    token.value = null;
    clearCsrfToken();
  }

  return { headerName, token, loading, ready, refresh, ensure, clear };
});
