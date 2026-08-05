import { defineStore } from "pinia";
import { computed, ref } from "vue";

import {
  changePassword as changePasswordRequest,
  currentUser,
  login as loginRequest,
  logout as logoutRequest,
  register as registerRequest,
} from "@/api/auth";
import type {
  CurrentUser,
  LoginRequest,
  PasswordChangeRequest,
  RegistrationRequest,
  RegistrationResult,
} from "@/api/auth";
import { isApplicationError } from "@/api/errors";
import { setSessionExpiredHandler } from "@/api/session-events";

import { useCsrfStore } from "./csrf";

let bootstrapPromise: Promise<void> | null = null;

export const useAuthStore = defineStore("auth", () => {
  const user = ref<CurrentUser | null>(null);
  const initialized = ref(false);
  const loading = ref(false);

  const authenticated = computed(() => user.value !== null);
  const isAdmin = computed(() => user.value?.roles.includes("ADMIN") ?? false);
  const displayName = computed(
    () => user.value?.nickname?.trim() || user.value?.username || "用户",
  );

  function clearLocalSession(): void {
    user.value = null;
    initialized.value = true;
    useCsrfStore().clear();
  }

  setSessionExpiredHandler(clearLocalSession);

  async function bootstrap(force = false): Promise<void> {
    if (initialized.value && !force) {
      return;
    }
    if (bootstrapPromise && !force) {
      return bootstrapPromise;
    }

    bootstrapPromise = (async () => {
      loading.value = true;
      try {
        user.value = await currentUser();
        initialized.value = true;
        await useCsrfStore().refresh();
      } catch (error) {
        if (isApplicationError(error) && error.status === 401) {
          clearLocalSession();
          return;
        }
        throw error;
      } finally {
        loading.value = false;
        bootstrapPromise = null;
      }
    })();
    return bootstrapPromise;
  }

  async function login(credentials: LoginRequest): Promise<void> {
    loading.value = true;
    try {
      user.value = await loginRequest(credentials);
      initialized.value = true;
      await useCsrfStore().refresh();
    } catch (error) {
      if (isApplicationError(error) && error.status === 401) {
        clearLocalSession();
      }
      throw error;
    } finally {
      loading.value = false;
    }
  }

  async function register(
    registration: RegistrationRequest,
  ): Promise<RegistrationResult> {
    loading.value = true;
    try {
      return await registerRequest(registration);
    } finally {
      loading.value = false;
    }
  }

  async function logout(): Promise<void> {
    loading.value = true;
    try {
      await useCsrfStore().ensure();
      await logoutRequest();
      clearLocalSession();
    } catch (error) {
      if (isApplicationError(error) && error.status === 401) {
        clearLocalSession();
        return;
      }
      throw error;
    } finally {
      loading.value = false;
    }
  }

  async function changePassword(request: PasswordChangeRequest): Promise<void> {
    loading.value = true;
    try {
      await useCsrfStore().ensure();
      await changePasswordRequest(request);
      clearLocalSession();
    } catch (error) {
      if (isApplicationError(error) && error.status === 401) {
        clearLocalSession();
      }
      throw error;
    } finally {
      loading.value = false;
    }
  }

  return {
    user,
    initialized,
    loading,
    authenticated,
    isAdmin,
    displayName,
    bootstrap,
    login,
    register,
    logout,
    changePassword,
    clearLocalSession,
  };
});
