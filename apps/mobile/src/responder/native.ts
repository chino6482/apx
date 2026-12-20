// "Respuestas JEC" native side (modules/apx-car, Android only): the WhatsApp responder's settings and a try-out with
// the same engine that answers a real message. The API key is typed here and kept by the native store; it never
// comes back to JS (only whether there is one and its last four characters).
import { Platform } from "react-native";

export type ResponderMode = "draft" | "auto";
export type ResponderProvider = "deepseek" | "gemini";

/** What the page reads: the key itself is not here. */
export type ResponderConfig = {
  /** This build has the native side. */
  available: boolean;
  /** Replies are on: incoming WhatsApp messages get a draft (or an automatic answer). */
  enabled: boolean;
  mode: ResponderMode;
  /** Seconds to wait after the last message of a burst before asking for the reply. */
  delaySec: number;
  provider: ResponderProvider;
  /** What the owner typed; "" means the provider's default (see defaultModel). */
  model: string;
  defaultModel: string;
  /** There is a key saved on the phone. */
  hasKey: boolean;
  /** Last four characters of the saved key, to recognise it; empty when there is none or it is too short. */
  keyHint: string;
  /** Names (as WhatsApp shows them) the responder never answers. */
  blocked: string[];
  /** Extra rules added to the sales script. */
  extraRules: string;
  /** Android granted this app access to notifications. */
  listener: boolean;
};

/** What the page can change. `apiKey` is only sent when the owner types a new one. */
export type ResponderPatch = {
  enabled?: boolean;
  mode?: ResponderMode;
  delaySec?: number;
  provider?: ResponderProvider;
  model?: string;
  apiKey?: string;
  clearKey?: boolean;
  blocked?: string[];
  extraRules?: string;
};

/** The try-out's answer: a reply, "nothing to say" (the model's NO_RESPONDER) or what went wrong. */
export type ResponderTest = { ok: boolean; reply: string; error: string; silent: boolean };

type RawConfig = Omit<ResponderConfig, "available">;

type NativeModule = {
  getConfig(): Promise<RawConfig>;
  setConfig(values: ResponderPatch): Promise<void>;
  test(text: string): Promise<ResponderTest>;
  isNotificationAccess(): Promise<boolean>;
  openNotificationAccess(): Promise<void>;
};

const OFF: ResponderConfig = {
  available: false,
  enabled: false,
  mode: "draft",
  delaySec: 4,
  provider: "deepseek",
  model: "",
  defaultModel: "deepseek-chat",
  hasKey: false,
  keyHint: "",
  blocked: [],
  extraRules: "",
  listener: false,
};

function load(): NativeModule | undefined {
  if (Platform.OS !== "android") return undefined;
  try {
    // A build without the module (or iOS) has none: replies are then simply unavailable.
    const { requireOptionalNativeModule } = require("expo-modules-core") as {
      requireOptionalNativeModule: (name: string) => NativeModule | null;
    };
    return requireOptionalNativeModule("JecResponder") ?? undefined;
  } catch {
    return undefined;
  }
}

const mod = load();

export const responderNative = {
  available: Boolean(mod),
  async config(): Promise<ResponderConfig> {
    if (!mod) return OFF;
    return { ...OFF, ...(await mod.getConfig()), available: true };
  },
  save: (patch: ResponderPatch): Promise<void> => mod?.setConfig(patch) ?? Promise.resolve(),
  async test(text: string): Promise<ResponderTest> {
    if (!mod) return { ok: false, reply: "", error: "sin respuesta nativa", silent: false };
    return mod.test(text);
  },
  isNotificationAccess: (): Promise<boolean> => mod?.isNotificationAccess() ?? Promise.resolve(false),
  openNotificationAccess: (): Promise<void> => mod?.openNotificationAccess() ?? Promise.resolve(),
};
