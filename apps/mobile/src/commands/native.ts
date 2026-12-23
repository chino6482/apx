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

/** What the phone needs for the heavier commands (screen, files, reminders) and what it keeps right now. */
export type AgentStatus = {
  /** The accessibility service is connected right now. */
  accessibility: boolean;
  /** The owner turned it on in the phone's settings (it may still be starting up). */
  accessibilityOn: boolean;
  /** Notes kept ("toma nota…"). */
  notes: number;
  /** Reminders waiting to ring. */
  reminders: number;
  /** Name of the folder picked for files; "" when none. */
  folder: string;
  /** The phone lets JecAgent set exact alarms (reminders to the minute). */
  exactAlarms: boolean;
  /** JecAgent's access to notifications is connected right now ("¿qué notificaciones tengo?"). */
  notifications: boolean;
  /** The owner turned on JecAgent in the phone's notification access settings. */
  notificationAccess: boolean;
  /** The phone lets JecAgent read contacts ("llama a Juan"). */
  contacts: boolean;
  /** The phone lets JecAgent read the calendar ("¿qué tengo hoy?"). */
  calendar: boolean;
  /** JecAgent has Do Not Disturb access: it can silence or vibrate the phone. */
  dnd: boolean;
  /** JecAgent can toggle airplane mode (secure settings granted once by computer). */
  airplane: boolean;
  /** The spoken summary of new notifications is on ("avísame de las notificaciones"). */
  summary: boolean;
  /** Every how many minutes that summary is said. */
  summaryEvery: number;
  /** JecAgent has a Gemini key for its eyes (it can look at the screen: "¿qué ves?"). */
  vision: boolean;
  /** Last four characters of that key; "" when none. */
  visionHint: string;
};

type RawConfig = Omit<CommandsConfig, "available">;

type NativeModule = {
  getConfig(): Promise<RawConfig>;
  setConfig(values: { enabled?: boolean }): Promise<void>;
  test(text: string): Promise<CommandTest>;
  getAgentStatus(): Promise<AgentStatus>;
  openAccessibilitySettings(): Promise<void>;
  openExactAlarmSettings(): Promise<void>;
  openNotificationAccessSettings(): Promise<void>;
  openDndAccessSettings(): Promise<void>;
  openAppSettings(): Promise<void>;
  pickFolder(): Promise<{ ok: boolean; folder: string }>;
  setVisionKey(key: string): Promise<void>;
};

const NO_STATUS: AgentStatus = {
  accessibility: false,
  accessibilityOn: false,
  notes: 0,
  reminders: 0,
  folder: "",
  exactAlarms: false,
  notifications: false,
  notificationAccess: false,
  contacts: false,
  calendar: false,
  dnd: false,
  airplane: false,
  summary: false,
  summaryEvery: 5,
  vision: false,
  visionHint: "",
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
  async agentStatus(): Promise<AgentStatus> {
    if (!mod) return NO_STATUS;
    return { ...NO_STATUS, ...(await mod.getAgentStatus()) };
  },
  openAccessibilitySettings: (): Promise<void> => mod?.openAccessibilitySettings() ?? Promise.resolve(),
  openExactAlarmSettings: (): Promise<void> => mod?.openExactAlarmSettings() ?? Promise.resolve(),
  openNotificationAccessSettings: (): Promise<void> =>
    mod?.openNotificationAccessSettings() ?? Promise.resolve(),
  openDndAccessSettings: (): Promise<void> => mod?.openDndAccessSettings() ?? Promise.resolve(),
  openAppSettings: (): Promise<void> => mod?.openAppSettings() ?? Promise.resolve(),
  async pickFolder(): Promise<{ ok: boolean; folder: string }> {
    if (!mod) return { ok: false, folder: "" };
    return mod.pickFolder();
  },
  saveVisionKey: (key: string): Promise<void> => mod?.setVisionKey(key) ?? Promise.resolve(),
};
