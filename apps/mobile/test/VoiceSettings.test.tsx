import { act, fireEvent, render, waitFor } from "@testing-library/react-native";
import { AppState } from "react-native";
import { t } from "../src/i18n";
import { VoiceSettings } from "../src/ui/VoiceSettings";
import { JEC_WAKE_WORDS, type VoiceRead } from "../src/wakeWords";

// The phone's voice module, as on an Android build with wake by voice turned on.
jest.mock("../modules/apx-voice", () => ({
  hasNativeVoice: true,
  nativeVoice: { wake: () => true, canOverlay: () => true, setWake: jest.fn(), openOverlaySettings: jest.fn() },
}));

// JecAgent's own phrases; the core's untouched defaults carry the agent's name (this phone's boss answers as Pino).
const jec = JEC_WAKE_WORDS;
const pino = ["Ok Pino", "Che Pino", "Hey Pino"];
const loaded = (wake_words: string[], ready: boolean | undefined = true): VoiceRead => ({
  state: "loaded",
  wake_words,
  ready,
  preparing: false,
});

function mount(load: () => Promise<VoiceRead>, online = true) {
  // Like the core: the words asked are saved and handed back.
  const saveWords = jest.fn(async (words: string[]) => ({ wake_words: [...words] }));
  const ui = render(<VoiceSettings name="Pino" load={load} saveWords={saveWords} online={online} />);
  return { ui, saveWords };
}

test("a failed read says APX's voice could not be read, and Retry reads it again", async () => {
  const load = jest
    .fn<Promise<VoiceRead>, []>()
    .mockResolvedValueOnce({ state: "unreachable" })
    .mockResolvedValue(loaded(jec));
  const { ui } = mount(load);
  const view = await ui;
  expect(await view.findByText(t("voiceUnreachable"))).toBeVisible();
  expect(view.queryByText(t("voiceWakeOff"))).toBeNull();
  await act(async () => fireEvent.press(view.getByRole("button", { name: t("retry") })));
  expect(await view.findByText("Oye Jack")).toBeVisible();
  expect(view.queryByText(t("voiceUnreachable"))).toBeNull();
  expect(view.getByText(t("voiceWakeHere"))).toBeVisible();
});

test("the screen reads again when the app comes back and when the core reconnects", async () => {
  const load = jest
    .fn<Promise<VoiceRead>, []>()
    .mockResolvedValueOnce({ state: "unreachable" })
    .mockResolvedValue(loaded(jec));
  const listeners: Array<(state: string) => void> = [];
  jest.spyOn(AppState, "addEventListener").mockImplementation((_event, listener) => {
    listeners.push(listener as (state: string) => void);
    return { remove: jest.fn() } as never;
  });
  const view = await mount(load).ui;
  expect(await view.findByText(t("voiceUnreachable"))).toBeVisible();
  await act(async () => {
    for (const listen of listeners) listen("active");
  });
  expect(await view.findByText("Hola Jack")).toBeVisible();

  expect(view.queryByText(t("voiceUnreachable"))).toBeNull();

  const offline = jest.fn<Promise<VoiceRead>, []>().mockResolvedValue(loaded(["Hola Roby"]));
  const saveWords = jest.fn(async (words: string[]) => ({ wake_words: [...words] }));
  const later = await render(<VoiceSettings name="Pino" load={offline} saveWords={saveWords} online={false} />);
  expect(offline).not.toHaveBeenCalled();
  expect(later.getByText(t("voiceUnreachable"))).toBeVisible();
  await later.rerender(<VoiceSettings name="Pino" load={offline} saveWords={saveWords} online />);
  expect(await later.findByText("Hola Roby")).toBeVisible();
  // A list the owner typed is left as it is.
  expect(saveWords).not.toHaveBeenCalled();
});

test("a core still listening to the agent's name (Ok Pino / Che Pino / Hey Pino) is switched to JecAgent's phrases", async () => {
  const { ui, saveWords } = mount(async () => loaded(pino));
  const view = await ui;
  await waitFor(() => expect(saveWords).toHaveBeenCalledWith(jec));
  expect(await view.findByText("JecAgent")).toBeVisible();
  expect(view.queryByText("Che Pino")).toBeNull();
  expect(view.getByText(t("voicePhrasesUsual"))).toBeVisible();
  expect(view.queryByRole("button", { name: t("voicePhrasesReset") })).toBeNull();
});

test("phrases are chips: add with the field, remove with the x, and go back to JecAgent's own", async () => {
  const { ui, saveWords } = mount(async () => loaded(jec));
  const view = await ui;
  expect(await view.findByText(t("voicePhrasesUsual"))).toBeVisible();
  expect(view.queryByRole("button", { name: t("voicePhrasesReset") })).toBeNull();

  await act(async () => fireEvent.changeText(view.getByLabelText(t("voicePhraseNew")), "  Hey   JecAgent "));
  await act(async () => fireEvent(view.getByLabelText(t("voicePhraseNew")), "submitEditing"));
  expect(saveWords).toHaveBeenLastCalledWith([...jec, "Hey JecAgent"]);
  expect(await view.findByText("Hey JecAgent")).toBeVisible();
  expect(view.getByText(t("voicePhrasesShared"))).toBeVisible();

  await act(async () =>
    fireEvent.press(view.getByRole("button", { name: t("voicePhraseRemove", { phrase: "Ok Jack" }) })),
  );
  expect(saveWords).toHaveBeenLastCalledWith(["Jec", "Jack", "JecAgent", "Oye Jack", "Hola Jack", "Hey JecAgent"]);

  await act(async () => fireEvent.press(view.getByRole("button", { name: t("voicePhrasesReset") })));
  // Back to the usual ones writes JecAgent's phrases: an empty list would bring "Ok Pino / Che Pino" back.
  expect(saveWords).toHaveBeenLastCalledWith(jec);
  await waitFor(() => expect(view.getByText("Ok Jack")).toBeVisible());
  expect(view.getByText(t("voicePhrasesUsual"))).toBeVisible();
});

test("earlier lists JecAgent saved (without the short name, without Jack) are updated to its current phrases", async () => {
  const first = ["JecAgent", "Oye JecAgent", "Hola JecAgent", "Ok JecAgent"];
  const a = mount(async () => loaded(first));
  const viewA = await a.ui;
  await waitFor(() => expect(a.saveWords).toHaveBeenCalledWith(jec));
  expect(await viewA.findByText("Jack")).toBeVisible();
  expect(viewA.queryByText("Ok JecAgent")).toBeNull();

  // The list saved before "Jack" (how the owner says it) was added.
  const second = ["Jec", "JecAgent", "Oye Jec", "Hola Jec", "Ok Jec"];
  const b = mount(async () => loaded(second));
  const viewB = await b.ui;
  await waitFor(() => expect(b.saveWords).toHaveBeenCalledWith(jec));
  expect(await viewB.findByText("Oye Jack")).toBeVisible();
});

test("calls not ready on the computer says so, and the phrases still show", async () => {
  const view = await mount(async () => loaded(jec, false)).ui;
  expect(await view.findByText(t("voiceWakeOff"))).toBeVisible();
  expect(view.getByText("Ok Jack")).toBeVisible();
});

test("a later failed read keeps the phrases it had and says it could not read them", async () => {
  const load = jest
    .fn<Promise<VoiceRead>, []>()
    .mockResolvedValueOnce(loaded(jec))
    .mockRejectedValue(new Error("socket closed"));
  const listeners: Array<(state: string) => void> = [];
  jest.spyOn(AppState, "addEventListener").mockImplementation((_event, listener) => {
    listeners.push(listener as (state: string) => void);
    return { remove: jest.fn() } as never;
  });
  const view = await mount(load).ui;
  expect(await view.findByText("Oye Jack")).toBeVisible();
  await act(async () => {
    for (const listen of listeners) listen("active");
  });
  expect(await view.findByText(t("voiceUnreachable"))).toBeVisible();
  expect(view.getByText("Oye Jack")).toBeVisible();
  expect(load).toHaveBeenCalledTimes(2);
});
