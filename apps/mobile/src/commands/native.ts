// "Comandos del teléfono" native side (modules/apx-voice, Android only): the general switch, the last command the
// phone took, and the try-out box that runs a typed command for real. The commands themselves are parsed and run in
// Kotlin (modules/apx-voice/android/.../commands/CommandRouter.kt and PhoneActions.kt).
import { Platform } from "react-native";

export type CommandsConfig = {
  /** This build has the native side. */
  available: boolean;
  /** The phone takes dictated commands (during a voice request) and the try-out box works. */
  enabled: boolean;
  /** The last command the phone took, as it was said or typed. */
  lastText: string;
  /** What the phone answered to it. */
  lastReply: string;
  lastOk: boolean;
  /** When it ran (ms since epoch); 0 when none yet. */
  lastAt: number;
};

export type CommandTest = {
  /** The sentence is one of the phone's commands. */
  matched: boolean;
  /** The phone could do it (e.g. it found the app, the torch exists). */
  ok: boolean;
  /** How the phone describes the command it took; "" when it took none. */
  command: string;
  /** What the phone answered; "" when it took none. */
  reply: string;
};

type RawConfig = Omit<CommandsConfig, "available">;

type NativeModule = {
  getConfig(): Promise<RawConfig>;
  setConfig(values: { enabled?: boolean }): Promise<void>;
  test(text: string): Promise<CommandTest>;
};

const OFF: CommandsConfig = {
  available: false,
  enabled: false,
  lastText: "",
  lastReply: "",
  lastOk: false,
  lastAt: 0,
};

function load(): NativeModule | undefined {
  if (Platform.OS !== "android") return undefined;
  try {
    // A build without the module (or iOS) has none: the page then says commands need the newer Android app.
    const { requireOptionalNativeModule } = require("expo-modules-core") as {
      requireOptionalNativeModule: (name: string) => NativeModule | null;
    };
    return requireOptionalNativeModule("JecCommands") ?? undefined;
  } catch {
    return undefined;
  }
}

const mod = load();

export const commandsNative = {
  available: Boolean(mod),
  async config(): Promise<CommandsConfig> {
    if (!mod) return OFF;
    return { ...OFF, ...(await mod.getConfig()), available: true };
  },
  save: (patch: { enabled?: boolean }): Promise<void> => mod?.setConfig(patch) ?? Promise.resolve(),
  async test(text: string): Promise<CommandTest> {
    if (!mod) return { matched: false, ok: false, command: "", reply: "" };
    return mod.test(text);
  },
};
