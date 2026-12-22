// "Chat JecAgent": la conversación con JecAgent dentro del teléfono, sin la PC en el medio (modules/apx-voice,
// Android only). El modelo es el guardado en Más › Respuestas JEC, con la memoria del superagente descargada en el
// equipo; los comandos del teléfono los hace el propio teléfono y lo que es para Pino queda en cola si la PC no está.
import { useCallback, useEffect, useState } from "react";
import { AppState, Text, TextInput, View } from "react-native";
import { t } from "../i18n";
import { type JecChatMessage, type JecChatStatus, jecChatNative } from "../jecchat/native";
import { Button, Card, GroupLabel, Screen, SubHeader, useType } from "../ui/kit";
import { makeStyles, useTheme } from "../ui/theme";

const EMPTY: JecChatStatus = {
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

export function JecChatPage({ back }: { back: () => void }) {
  const type = useType();
  const theme = useTheme();
  const s = useStyles();
  const [messages, setMessages] = useState<JecChatMessage[]>([]);
  const [status, setStatus] = useState<JecChatStatus>(EMPTY);
  const [typed, setTyped] = useState("");
  const [busy, setBusy] = useState(false);
  const [note, setNote] = useState("");

  const read = useCallback(() => {
    if (!jecChatNative.available) return;
    setMessages(jecChatNative.history());
    setStatus(jecChatNative.status());
  }, []);

  useEffect(() => {
    read();
    // La memoria y la cola avanzan en segundo plano: al volver a la app se leen otra vez.
    const sub = AppState.addEventListener("change", (next) => {
      if (next === "active") read();
    });
    return () => sub.remove();
  }, [read]);

  const send = () => {
    const text = typed.trim();
    if (!text || busy) return;
    setTyped("");
    setBusy(true);
    setNote("");
    setMessages(jecChatNative.history());
    jecChatNative
      .send(text)
      .then(() => {
        setBusy(false);
        read();
      })
      .catch((error: unknown) => {
        setBusy(false);
        setNote(error instanceof Error ? error.message : String(error));
        read();
      });
  };

  const sync = () => {
    setNote("");
    jecChatNative
      .syncMemory()
      .then((r) => {
        setNote(r.ok ? t("jecChatSynced", { n: r.count }) : t("jecChatSyncOff"));
        read();
      })
      .catch(() => undefined);
  };

  const flush = () => {
    setNote("");
    jecChatNative
      .flushOutbox()
      .then((r) => {
        setNote(r.sent > 0 ? t("jecChatFlushed", { n: r.sent }) : t("jecChatFlushOff"));
        read();
      })
      .catch(() => undefined);
  };

  const clear = () => {
    jecChatNative.clear();
    setNote("");
    read();
  };

  const voice = status.model
    ? t("jecChatVoiceReady")
    : status.modelFailed
      ? t("jecChatVoiceFailed")
      : t("jecChatVoiceLoading");
  const speak = status.voice
    ? t("jecChatSpeakReady")
    : status.voiceFailed
      ? t("jecChatSpeakFailed")
      : t("jecChatSpeakLoading");

  return (
    <View style={s.page}>
      <SubHeader title={t("jecChatTitle")} back={back} />
      {!jecChatNative.available ? (
        <Screen>
          <Text style={type.muted}>{t("commandsUnavailable")}</Text>
        </Screen>
      ) : (
        <Screen gap={12}>
          <Text style={type.muted}>{t("jecChatHelp")}</Text>
          <Card style={s.field}>
            <Text style={type.meta}>{voice}</Text>
            <Text style={type.meta}>{speak}</Text>
            <Text style={type.meta}>
              {status.hasKey ? t("jecChatKeyOk") : t("jecChatNoKey")}
            </Text>
            <Text style={type.meta}>
              {status.memoryCount > 0 ? t("jecChatMemory", { n: status.memoryCount }) : t("jecChatMemoryNone")}
            </Text>
            {status.outbox > 0 ? (
              <Text style={[type.meta, { color: theme.tones.warning.fg }]}>{t("jecChatOutbox", { n: status.outbox })}</Text>
            ) : null}
            <View style={s.actions}>
              <Button
                label={t("jecChatSync")}
                variant="secondary"
                size="sm"
                icon="RefreshCw"
                disabled={!status.paired}
                onPress={sync}
              />
              {status.outbox > 0 ? (
                <Button label={t("jecChatFlush")} variant="secondary" size="sm" icon="Send" onPress={flush} />
              ) : null}
            </View>
            {note ? <Text style={type.meta}>{note}</Text> : null}
          </Card>

          <GroupLabel label={t("jecChatConversation")} />
          {messages.length === 0 ? (
            <Text style={type.muted}>{t("jecChatEmpty")}</Text>
          ) : (
            messages.map((m, i) => (
              <View
                key={`${m.at}-${i}`}
                style={[s.bubble, m.role === "user" ? s.mine : s.theirs, m.role === "user" && { backgroundColor: theme.tones.brand.bg }]}
              >
                <Text style={[s.bubbleText, m.role === "user" && { color: theme.tones.brand.fg }]}>{m.text}</Text>
              </View>
            ))
          )}
          {busy ? <Text style={type.meta}>{t("jecChatThinking")}</Text> : null}

          <View style={s.inputRow}>
            <TextInput
              style={[s.input, { color: theme.fg, borderColor: theme.border, backgroundColor: theme.bg }]}
              value={typed}
              onChangeText={setTyped}
              placeholder={t("jecChatPlaceholder")}
              placeholderTextColor={theme.fgSubtle}
              multiline
              onSubmitEditing={send}
              editable={!busy}
            />
            <Button label={t("jecChatSend")} icon="Send" size="md" busy={busy} onPress={send} />
          </View>
          {messages.length > 0 ? (
            <Button label={t("jecChatClear")} variant="ghost" size="sm" icon="Trash2" onPress={clear} />
          ) : null}
        </Screen>
      )}
    </View>
  );
}

const useStyles = makeStyles((theme) => ({
  page: { flex: 1, backgroundColor: theme.bg },
  field: { gap: 6, paddingVertical: 12 },
  actions: { flexDirection: "row", gap: 8, flexWrap: "wrap", marginTop: 4 },
  bubble: { borderRadius: theme.radiusMd, paddingHorizontal: 12, paddingVertical: 8, maxWidth: "88%" },
  mine: { alignSelf: "flex-end" },
  theirs: { alignSelf: "flex-start", backgroundColor: theme.fill },
  bubbleText: { color: theme.fg, fontSize: 15, lineHeight: 21 },
  inputRow: { flexDirection: "row", alignItems: "flex-end", gap: 8 },
  input: {
    flex: 1,
    borderWidth: 1,
    borderRadius: theme.radiusMd,
    paddingHorizontal: 12,
    paddingVertical: 8,
    fontSize: 15,
    maxHeight: 120,
  },
}));
