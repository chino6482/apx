// "Respuestas JEC": WhatsApp replies written by the phone itself (modules/apx-car, Android only). This page turns
// them on, picks draft or automatic, sets the wait, the provider and its key, the contacts never answered and the
// extra rules, and tries the engine with one sample message. See src/responder/native.ts.
import { useCallback, useEffect, useState } from "react";
import { AppState, Text, TextInput, View } from "react-native";
import { t } from "../i18n";
import {
  type ResponderConfig,
  type ResponderMode,
  type ResponderPatch,
  type ResponderProvider,
  responderNative,
} from "../responder/native";
import { Button, Card, GroupLabel, IconTile, ListGroup, ListRow, Screen, Segmented, SubHeader, Toggle, useType } from "../ui/kit";
import { makeStyles, useTheme } from "../ui/theme";

/** The message "Probar" sends to the engine; nothing goes to WhatsApp. */
const SAMPLE = "Hola, precio de Netflix?";

const DEFAULT_MODELS: Record<ResponderProvider, string> = {
  deepseek: "deepseek-chat",
  gemini: "gemini-2.5-flash",
};

export function ResponderPage({ back }: { back: () => void }) {
  const type = useType();
  const theme = useTheme();
  const s = useStyles();
  const [cfg, setCfg] = useState<ResponderConfig | null>(null);
  // The key is typed here and handed to the native store, which never sends it back.
  const [keyInput, setKeyInput] = useState("");
  // Shown right after the key is saved: the field empties, so a "guardada" line is the only sign it worked.
  const [keySaved, setKeySaved] = useState(false);
  const [delay, setDelay] = useState("4");
  const [model, setModel] = useState("");
  const [blocked, setBlocked] = useState("");
  const [extra, setExtra] = useState("");
  const [testing, setTesting] = useState(false);
  const [result, setResult] = useState<{ ok: boolean; text: string } | null>(null);

  useEffect(() => {
    let live = true;
    responderNative
      .config()
      .then((config) => {
        if (!live) return;
        setCfg(config);
        setDelay(String(config.delaySec));
        setModel(config.model);
        setBlocked(config.blocked.join("\n"));
        setExtra(config.extraRules);
      })
      .catch(() => undefined);
    return () => {
      live = false;
    };
  }, []);

  // Back from Android's settings: the notification access may have changed.
  useEffect(() => {
    const sub = AppState.addEventListener("change", (state) => {
      if (state !== "active") return;
      responderNative
        .isNotificationAccess()
        .then((on) => setCfg((c) => (c && c.listener !== on ? { ...c, listener: on } : c)))
        .catch(() => undefined);
    });
    return () => sub.remove();
  }, []);

  /** Shows the change at once and hands it to the phone's store. */
  const apply = useCallback((patch: ResponderPatch, view: Partial<ResponderConfig>) => {
    setCfg((c) => (c ? { ...c, ...view } : c));
    responderNative.save(patch).catch(() => undefined);
  }, []);

  const commitDelay = () => {
    const parsed = Number.parseInt(delay, 10);
    const secs = Number.isFinite(parsed) ? Math.max(1, Math.min(60, parsed)) : 4;
    setDelay(String(secs));
    apply({ delaySec: secs }, { delaySec: secs });
  };
  const commitModel = () => {
    const name = model.trim();
    apply({ model: name }, { model: name });
  };
  const commitBlocked = () => {
    const list = blocked
      .split("\n")
      .map((line) => line.trim())
      .filter((line) => line.length > 0);
    setBlocked(list.join("\n"));
    apply({ blocked: list }, { blocked: list });
  };
  const commitExtra = () => {
    const rules = extra.trim();
    setExtra(rules);
    apply({ extraRules: rules }, { extraRules: rules });
  };
  const commitKey = () => {
    const key = keyInput.trim();
    // Never erase a saved key with an empty field: it can be saved again only with new text.
    if (!key) return;
    setKeyInput("");
    responderNative
      .save({ apiKey: key })
      .then(() => {
        setCfg((c) => (c ? { ...c, hasKey: true, keyHint: key.length >= 8 ? key.slice(-4) : "" } : c));
        setKeySaved(true);
      })
      .catch(() => undefined);
  };
  const typeKey = (text: string) => {
    setKeyInput(text);
    setKeySaved(false);
  };
  const pickProvider = (provider: ResponderProvider) => {
    setModel("");
    apply({ provider, model: "" }, { provider, model: "", defaultModel: DEFAULT_MODELS[provider] });
  };
  const runTest = () => {
    setTesting(true);
    setResult(null);
    responderNative
      .test(SAMPLE)
      .then((out) => {
        setTesting(false);
        if (out.silent) setResult({ ok: true, text: t("responderTestSilent") });
        else if (out.ok) setResult({ ok: true, text: out.reply });
        else setResult({ ok: false, text: t("responderFailed", { error: out.error }) });
      })
      .catch((error: unknown) => {
        setTesting(false);
        setResult({ ok: false, text: t("responderFailed", { error: error instanceof Error ? error.message : String(error) }) });
      });
  };

  return (
    <View style={s.page}>
      <SubHeader title={t("responderTitle")} back={back} />
      {!cfg ? null : !cfg.available ? (
        <Screen>
          <Text style={type.muted}>{t("responderUnavailable")}</Text>
        </Screen>
      ) : (
        <Screen gap={12}>
          <ListGroup>
            <ListRow
              label={t("responderEnabled")}
              sub={t("responderEnabledHelp")}
              wrap
              leading={<IconTile icon="MessageSquare" tone="brand" />}
              trailing={
                <Toggle
                  value={cfg.enabled}
                  label={t("responderEnabled")}
                  onChange={(on) => apply({ enabled: on }, { enabled: on })}
                />
              }
              chevron={false}
            />
          </ListGroup>

          <GroupLabel label={t("responderMode")} />
          <Segmented<ResponderMode>
            value={cfg.mode}
            options={[
              { value: "draft", label: t("responderModeDraft") },
              { value: "auto", label: t("responderModeAuto") },
            ]}
            onChange={(mode) => apply({ mode }, { mode })}
          />
          <Text style={[type.meta, s.help]}>{cfg.mode === "auto" ? t("responderModeAutoHelp") : t("responderModeDraftHelp")}</Text>

          <Card style={s.field}>
            <Text style={s.label}>{t("responderDelay")}</Text>
            <TextInput
              value={delay}
              onChangeText={setDelay}
              onEndEditing={commitDelay}
              onBlur={commitDelay}
              keyboardType="number-pad"
              maxLength={2}
              accessibilityLabel={t("responderDelay")}
              style={s.input}
            />
            <Text style={type.meta}>{t("responderDelayHelp")}</Text>
          </Card>

          <GroupLabel label={t("responderProvider")} />
          <Segmented<ResponderProvider>
            value={cfg.provider}
            options={[
              { value: "deepseek", label: "DeepSeek" },
              { value: "gemini", label: "Gemini" },
            ]}
            onChange={pickProvider}
          />
          <Card style={s.field}>
            <Text style={s.label}>{t("responderApiKey")}</Text>
            <TextInput
              value={keyInput}
              onChangeText={typeKey}
              onEndEditing={commitKey}
              onSubmitEditing={commitKey}
              secureTextEntry
              autoCapitalize="none"
              autoCorrect={false}
              placeholder={cfg.hasKey ? t("responderApiKeySaved", { hint: cfg.keyHint }) : t("responderApiKeyPlaceholder")}
              placeholderTextColor={theme.fgSubtle}
              accessibilityLabel={t("responderApiKey")}
              style={s.input}
            />
            <Button
              label={t("responderKeySave")}
              icon="Check"
              variant="primary"
              disabled={keyInput.trim().length === 0}
              style={{ alignSelf: "stretch" }}
              onPress={commitKey}
            />
            {keySaved ? (
              <Text style={[type.meta, { color: theme.tones.brand.fg }]}>
                {t("responderKeySavedOk", { hint: cfg.keyHint })}
              </Text>
            ) : null}
            <Text style={type.meta}>
              {cfg.hasKey ? t("responderApiKeyHelp", { hint: cfg.keyHint }) : t("responderApiKeyMissing")}
            </Text>
          </Card>
          <Card style={s.field}>
            <Text style={s.label}>{t("responderModel")}</Text>
            <TextInput
              value={model}
              onChangeText={setModel}
              onEndEditing={commitModel}
              onBlur={commitModel}
              autoCapitalize="none"
              autoCorrect={false}
              placeholder={cfg.defaultModel}
              placeholderTextColor={theme.fgSubtle}
              accessibilityLabel={t("responderModel")}
              style={s.input}
            />
            <Text style={type.meta}>{t("responderModelHelp", { model: cfg.defaultModel })}</Text>
          </Card>

          <Button
            label={testing ? t("responderTestBusy") : t("responderTest")}
            icon="Play"
            variant="secondary"
            busy={testing}
            disabled={!cfg.hasKey}
            style={{ alignSelf: "stretch" }}
            onPress={runTest}
          />
          {result ? (
            <Card style={s.result}>
              <Text style={[type.meta, { color: result.ok ? theme.fgSubtle : theme.tones.danger.fg }]}>
                {result.ok ? t("responderTestSample", { text: SAMPLE }) : t("responderTest")}
              </Text>
              <Text style={s.resultText}>{result.text}</Text>
            </Card>
          ) : null}

          <Card style={s.field}>
            <Text style={s.label}>{t("responderBlocked")}</Text>
            <TextInput
              value={blocked}
              onChangeText={setBlocked}
              onEndEditing={commitBlocked}
              onBlur={commitBlocked}
              multiline
              autoCapitalize="words"
              placeholder={t("responderBlockedPlaceholder")}
              placeholderTextColor={theme.fgSubtle}
              accessibilityLabel={t("responderBlocked")}
              style={[s.input, s.multiline]}
            />
            <Text style={type.meta}>{t("responderBlockedHelp")}</Text>
          </Card>

          <Card style={s.field}>
            <Text style={s.label}>{t("responderExtra")}</Text>
            <TextInput
              value={extra}
              onChangeText={setExtra}
              onEndEditing={commitExtra}
              onBlur={commitExtra}
              multiline
              placeholder={t("responderExtraPlaceholder")}
              placeholderTextColor={theme.fgSubtle}
              accessibilityLabel={t("responderExtra")}
              style={[s.input, s.multiline]}
            />
            <Text style={type.meta}>{t("responderExtraHelp")}</Text>
          </Card>

          <GroupLabel label={t("responderListener")} />
          <ListGroup>
            <ListRow
              label={t("responderListener")}
              sub={t("responderListenerHelp")}
              wrap
              leading={<IconTile icon={cfg.listener ? "Bell" : "BellOff"} tone={cfg.listener ? "brand" : "warning"} />}
              detail={cfg.listener ? t("responderListenerOn") : t("responderListenerOff")}
              detailColor={cfg.listener ? theme.tones.brand.fg : theme.tones.warning.fg}
              onPress={() => void responderNative.openNotificationAccess()}
            />
          </ListGroup>
        </Screen>
      )}
    </View>
  );
}

const useStyles = makeStyles((theme) => ({
  page: { flex: 1, backgroundColor: theme.bg },
  help: { paddingHorizontal: 4 },
  field: { gap: 6, paddingVertical: 12 },
  label: { color: theme.fgSubtle, fontSize: 12 },
  input: {
    color: theme.fg,
    backgroundColor: theme.bg,
    borderColor: theme.border,
    borderWidth: 1,
    borderRadius: theme.radiusMd,
    paddingHorizontal: 12,
    paddingVertical: 8,
    fontSize: 15,
  },
  multiline: { minHeight: 80, textAlignVertical: "top" },
  result: { gap: 6 },
  resultText: { color: theme.fg, fontSize: 15, lineHeight: 21 },
}));
