// "Comandos del teléfono": lo que JecAgent hace por su cuenta en el teléfono, sin la computadora (modules/apx-voice,
// Android only). El interruptor general, la lista de lo que entiende y una caja para probar un comando escrito a mano
// y ver qué hace de verdad. See src/commands/native.ts.
import { useCallback, useEffect, useState } from "react";
import { AppState, Text, TextInput, View } from "react-native";
import { type AgentStatus, type CommandTest, type CommandsConfig, commandsNative } from "../commands/native";
import { t } from "../i18n";
import { Button, Card, GroupLabel, IconTile, ListGroup, ListRow, Screen, SubHeader, Toggle, useType } from "../ui/kit";
import { makeStyles, useTheme } from "../ui/theme";

export function CommandsPage({ back }: { back: () => void }) {
  const type = useType();
  const theme = useTheme();
  const s = useStyles();
  const [cfg, setCfg] = useState<CommandsConfig | null>(null);
  const [status, setStatus] = useState<AgentStatus | null>(null);
  const [typed, setTyped] = useState("");
  const [testing, setTesting] = useState(false);
  const [result, setResult] = useState<{ text: string; test: CommandTest } | null>(null);
  const [visionKey, setVisionKey] = useState("");

  const read = useCallback(() => {
    commandsNative
      .config()
      .then(setCfg)
      .catch(() => undefined);
    commandsNative
      .agentStatus()
      .then(setStatus)
      .catch(() => undefined);
  }, []);

  useEffect(() => {
    read();
    // Al volver de Ajustes (accesibilidad, alarmas) se lee otra vez si quedó activada.
    const sub = AppState.addEventListener("change", (next) => {
      if (next === "active") read();
    });
    return () => sub.remove();
  }, [read]);

  const toggle = (on: boolean) => {
    setCfg((c) => (c ? { ...c, enabled: on } : c));
    commandsNative.save({ enabled: on }).catch(() => undefined);
  };

  const pick = () => {
    commandsNative
      .pickFolder()
      .then(() => read())
      .catch(() => undefined);
  };

  // La clave de los ojos (Gemini, solo para ver la pantalla): se guarda en el teléfono y no vuelve a mostrarse.
  const saveEyes = () => {
    const key = visionKey.trim();
    if (!key) return;
    commandsNative
      .saveVisionKey(key)
      .then(() => {
        setVisionKey("");
        read();
      })
      .catch(() => undefined);
  };

  const runTest = () => {
    const text = typed.trim();
    if (!text) return;
    setTesting(true);
    setResult(null);
    commandsNative
      .test(text)
      .then((out) => {
        setTesting(false);
        setResult({ text, test: out });
        read();
      })
      .catch((error: unknown) => {
        setTesting(false);
        setResult({
          text,
          test: { matched: true, ok: false, command: "", reply: error instanceof Error ? error.message : String(error) },
        });
      });
  };

  return (
    <View style={s.page}>
      <SubHeader title={t("commandsTitle")} back={back} />
      {!cfg ? null : !cfg.available ? (
        <Screen>
          <Text style={type.muted}>{t("commandsUnavailable")}</Text>
        </Screen>
      ) : (
        <Screen gap={12}>
          <ListGroup>
            <ListRow
              label={t("commandsEnabled")}
              sub={t("commandsEnabledHelp")}
              wrap
              leading={<IconTile icon="Smartphone" tone="brand" />}
              trailing={<Toggle value={cfg.enabled} label={t("commandsEnabled")} onChange={toggle} />}
              chevron={false}
            />
          </ListGroup>

          <GroupLabel label={t("commandsOnPhone")} />
          <Card style={s.field}>
            <Text style={type.meta}>{t("commandsAccessibility")}</Text>
            <Text style={s.examples}>
              {status?.accessibility ? t("commandsAccessibilityOn") : t("commandsAccessibilityOff")}
            </Text>
            {status && !status.accessibility ? (
              <Button
                label={t("commandsAccessibilityEnable")}
                icon="Settings"
                style={{ alignSelf: "stretch" }}
                onPress={() => {
                  commandsNative.openAccessibilitySettings().catch(() => undefined);
                }}
              />
            ) : null}
            <Text style={type.meta}>{t("commandsEyes")}</Text>
            <Text style={s.examples}>
              {status?.vision ? t("commandsEyesOn", { hint: status.visionHint }) : t("commandsEyesOff")}
            </Text>
            {!status?.vision ? (
              <>
                <TextInput
                  value={visionKey}
                  onChangeText={setVisionKey}
                  placeholder={t("commandsEyesPlaceholder")}
                  placeholderTextColor={theme.fgSubtle}
                  secureTextEntry
                  autoCapitalize="none"
                  autoCorrect={false}
                  style={s.input}
                />
                <Button label={t("commandsEyesSave")} style={{ alignSelf: "stretch" }} onPress={saveEyes} />
              </>
            ) : null}
            <Text style={type.meta}>{t("commandsFolder")}</Text>
            <Text style={s.examples}>
              {status?.folder ? t("commandsFolderOn", { folder: status.folder }) : t("commandsFolderNone")}
            </Text>
            <Button label={t("commandsFolderPick")} icon="Folder" style={{ alignSelf: "stretch" }} onPress={pick} />
            {status && !status.exactAlarms ? (
              <>
                <Text style={[type.meta, { color: theme.tones.danger.fg }]}>{t("commandsExactOff")}</Text>
                <Button
                  label={t("commandsExactAllow")}
                  icon="Bell"
                  style={{ alignSelf: "stretch" }}
                  onPress={() => {
                    commandsNative.openExactAlarmSettings().catch(() => undefined);
                  }}
                />
              </>
            ) : null}
            <Text style={type.meta}>{t("commandsNotifs")}</Text>
            <Text style={s.examples}>
              {status?.notifications ? t("commandsNotifsOn") : t("commandsNotifsOff")}
            </Text>
            {status && !status.notifications ? (
              <Button
                label={t("commandsNotifsEnable")}
                icon="Bell"
                style={{ alignSelf: "stretch" }}
                onPress={() => {
                  commandsNative.openNotificationAccessSettings().catch(() => undefined);
                }}
              />
            ) : null}
            <Text style={type.meta}>{t("commandsSummary")}</Text>
            <Text style={s.examples}>
              {status?.summary ? t("commandsSummaryOn", { n: status.summaryEvery }) : t("commandsSummaryOff")}
            </Text>
            <Text style={type.meta}>{t("commandsSound")}</Text>
            <Text style={s.examples}>
              {status?.dnd ? t("commandsSoundOn") : t("commandsSoundOff")}
            </Text>
            {status && !status.dnd ? (
              <Button
                label={t("commandsSoundEnable")}
                icon="Bell"
                style={{ alignSelf: "stretch" }}
                onPress={() => {
                  commandsNative.openDndAccessSettings().catch(() => undefined);
                }}
              />
            ) : null}
            <Text style={type.meta}>{t("commandsPerms")}</Text>
            <Text style={s.examples}>
              {status && status.contacts && status.calendar ? t("commandsPermsOn") : t("commandsPermsOff")}
            </Text>
            {status && !(status.contacts && status.calendar) ? (
              <Button
                label={t("commandsPermsOpen")}
                icon="Settings"
                style={{ alignSelf: "stretch" }}
                onPress={() => {
                  commandsNative.openAppSettings().catch(() => undefined);
                }}
              />
            ) : null}
            <Text style={type.meta}>{t("commandsKept", { r: status?.reminders ?? 0, n: status?.notes ?? 0 })}</Text>
          </Card>

          <GroupLabel label={t("commandsListTitle")} />
          <Card style={s.field}>
            <Text style={[type.meta, s.help]}>{t("commandsListHelp")}</Text>
            <Text style={s.examples}>{t("commandsExamples")}</Text>
            <Text style={[type.meta, s.help]}>{t("commandsSafe")}</Text>
          </Card>

          <GroupLabel label={t("commandsTryTitle")} />
          <Card style={s.field}>
            <TextInput
              value={typed}
              onChangeText={setTyped}
              onSubmitEditing={runTest}
              placeholder={t("commandsTryPlaceholder")}
              placeholderTextColor={theme.fgSubtle}
              accessibilityLabel={t("commandsTryTitle")}
              returnKeyType="send"
              submitBehavior="submit"
              autoCapitalize="none"
              autoCorrect={false}
              style={s.input}
            />
            <Button
              label={t("commandsTryButton")}
              icon="Play"
              variant="primary"
              disabled={testing || typed.trim().length === 0}
              style={{ alignSelf: "stretch" }}
              onPress={runTest}
            />
            {result ? (
              <Card style={s.result}>
                <Text style={[type.meta, { color: result.test.ok ? theme.fgSubtle : theme.tones.danger.fg }]}>
                  {result.test.matched
                    ? t("commandsDid") + (result.test.command ? ` · ${result.test.command}` : "")
                    : t("commandsNoMatch")}
                </Text>
                {result.test.reply ? <Text style={s.resultText}>{result.test.reply}</Text> : null}
              </Card>
            ) : null}
          </Card>

          {cfg.lastText ? (
            <>
              <GroupLabel label={t("commandsLastTitle")} />
              <Card style={s.field}>
                <Text style={type.meta}>{cfg.lastText}</Text>
                <Text style={s.resultText}>{cfg.lastReply}</Text>
              </Card>
            </>
          ) : null}
        </Screen>
      )}
    </View>
  );
}

const useStyles = makeStyles((theme) => ({
  page: { flex: 1, backgroundColor: theme.bg },
  help: { paddingHorizontal: 0 },
  field: { gap: 6, paddingVertical: 12 },
  examples: { color: theme.fg, fontSize: 14, lineHeight: 21 },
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
  result: { gap: 6 },
  resultText: { color: theme.fg, fontSize: 15, lineHeight: 21 },
}));
