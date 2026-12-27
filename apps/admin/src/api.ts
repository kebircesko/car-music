import axios from "axios";
import type { Tokens } from "../../../packages/shared/index";
// Session storage by default; localStorage only when "Më mbaj të kyçur" is chosen.
const KEY = "car-music-session";
let store: Storage = localStorage.getItem(KEY) ? localStorage : sessionStorage;
let tokens: Tokens | null = JSON.parse(store.getItem(KEY) ?? "null");
export const api = axios.create({ baseURL: "/api" });
export const setTokens = (value: Tokens | null, remember?: boolean) => {
  tokens = value;
  if (remember !== undefined) store = remember ? localStorage : sessionStorage;
  localStorage.removeItem(KEY);
  sessionStorage.removeItem(KEY);
  if (value) store.setItem(KEY, JSON.stringify(value));
};
export const loggedIn = () => tokens !== null;
api.interceptors.request.use((config) => {
  if (tokens) config.headers.Authorization = `Bearer ${tokens.accessToken}`;
  return config;
});
let refreshing: Promise<Tokens> | null = null;
api.interceptors.response.use(
  (response) => response,
  async (error) => {
    const config = error.config;
    if (
      error.response?.status !== 401 ||
      !tokens ||
      config._retry ||
      config.url?.includes("/auth/")
    )
      throw error;
    config._retry = true;
    refreshing ??= axios
      .post<Tokens>("/api/auth/refresh", { refreshToken: tokens.refreshToken })
      .then((r) => {
        setTokens(r.data);
        return r.data;
      })
      .catch((e) => {
        setTokens(null);
        window.dispatchEvent(new Event("session-expired"));
        throw e;
      })
      .finally(() => {
        refreshing = null;
      });
    await refreshing;
    return api(config);
  },
);
export const errorText = (e: unknown) => {
  if (axios.isAxiosError(e)) {
    if (!e.response || (e.response.status >= 500 && !e.response.data?.error)) {
      return "Lidhja me serverin dështoi. Kontrollo që serveri është ndezur dhe provo përsëri me “Rifresko”.";
    }
    return e.response.data?.error ?? e.message;
  }
  return e instanceof Error ? e.message : String(e);
};
