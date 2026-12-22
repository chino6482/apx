// El chat de JecAgent dentro del teléfono (modules/apx-voice, Android only): historial guardado en el equipo, el
// envío de un mensaje (un comando del teléfono, o el modelo del teléfono con la memoria del superagente, o algo que
// se le pasa a Pino), y el estado de lo que lo hace independiente de la PC.
import { Platform } from "react-native";

export type JecChatMessage = { role: "user" | "jec"; text: string; at: number };

export type JecChatKind = "command" | "answer" | "pino" | "memory" | "error";

export type JecChatReply = {
  kind: JecChatKind;
  /** Lo que JecAgent contesta (se muestra en el chat). */
  reply: string;
  /** En un encargo a Pino o una nota de memoria: el texto que se le pasó / se guardó. */
  said?: string;
};

export type JecChatStatus = {
  /** El modelo de voz offline (Vosk) ya está cargado. */
  model: boolean;
  modelLoading: boolean;
  modelFailed: boolean;
  /** La voz que habla (Piper offline) ya está cargada. */
  voice: boolean;
  voiceLoading: boolean;
  voiceFailed: boolean;
  /** Hay clave del modelo en Más › Respuestas JEC. */
  hasKey: boolean;
  /** La app está vinculada a una PC. */
  paired: boolean;
  /** Notas de la memoria del superagente que hay guardadas en el teléfono. */
  memoryCount: number;
  /** Cuándo se bajó esa memoria (ms); 0 si nunca. */
  memoryAt: number;
  /** Encargos/notas esperando que la PC esté para entregarse. */
  outbox: number;
  /** El teléfono está escuchando su nombre. */
  wake: boolean;
};

type Native = {
  history(): string;
  clear(): boolean;
  send(text: string): Promise<JecChatReply>;
  status(): JecChatStatus;
  syncMemory(): Promise<{ ok: boolean; count: number }>;
  flushOutbox(): Promise<{ sent: number; left: number }>;
};

const OFF: JecChatStatus = {
  model: false,
  modelLoading: false,
  modelFailed: false,
  voice: false,
  voiceLoading: false,
  voiceFailed: false,
  hasKey: false,
  paired: false,
  memoryCount: 0,
  memoryAt: 0,
  outbox: 0,
  wake: false,
};

function load(): Native | undefined {
  if (Platform.OS !== "android") return undefined;
  try {
    const { requireOptionalNativeModule } = require("expo-modules-core") as {
      requireOptionalNativeModule: (name: string) => Native | null;
    };
    return requireOptionalNativeModule("JecChat") ?? undefined;
  } catch {
    return undefined;
  }
}

const mod = load();

export const jecChatNative = {
  available: Boolean(mod),
  history(): JecChatMessage[] {
    if (!mod) return [];
    try {
      const parsed = JSON.parse(mod.history()) as JecChatMessage[];
      return Array.isArray(parsed) ? parsed : [];
    } catch {
      return [];
    }
  },
  clear: () => mod?.clear() ?? false,
  async send(text: string): Promise<JecChatReply> {
    if (!mod) return { kind: "error", reply: "Sin JecAgent nativo en este teléfono." };
    return mod.send(text);
  },
  status: (): JecChatStatus => mod?.status() ?? OFF,
  syncMemory: () => mod?.syncMemory() ?? Promise.resolve({ ok: false, count: 0 }),
  flushOutbox: () => mod?.flushOutbox() ?? Promise.resolve({ sent: 0, left: 0 }),
};
