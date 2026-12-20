import { act, fireEvent, render } from "@testing-library/react-native";
import { t } from "../src/i18n";
import { responderNative } from "../src/responder/native";
import { ResponderPage } from "../src/pages/ResponderPage";

// The phone's responder module (modules/apx-car, JecResponder), as an Android build with it has it.
jest.mock("../src/responder/native", () => ({
  responderNative: {
    available: true,
    config: jest.fn(),
    save: jest.fn(async () => undefined),
    test: jest.fn(),
    isNotificationAccess: jest.fn(async () => true),
    openNotificationAccess: jest.fn(async () => undefined),
  },
}));

const native = responderNative as unknown as {
  config: jest.Mock;
  save: jest.Mock;
  test: jest.Mock;
  openNotificationAccess: jest.Mock;
};

const CONFIG = {
  available: true,
  enabled: false,
  mode: "draft" as const,
  delaySec: 4,
  provider: "deepseek" as const,
  model: "",
  defaultModel: "deepseek-chat",
  hasKey: true,
  keyHint: "a1b2",
  blocked: ["Josdeymar Camacho"],
  extraRules: "",
  listener: true,
};

beforeEach(() => {
  native.config.mockResolvedValue({ ...CONFIG });
});

test("the page shows the settings it reads from the phone, and turning replies on saves it", async () => {
  const ui = await render(<ResponderPage back={jest.fn()} />);
  expect(await ui.findByText(t("responderEnabled"))).toBeVisible();
  expect(ui.getByPlaceholderText(t("responderApiKeySaved", { hint: "a1b2" }))).toBeTruthy();
  expect(ui.getByDisplayValue("Josdeymar Camacho")).toBeTruthy();
  await act(async () => fireEvent.press(ui.getByRole("switch", { name: t("responderEnabled") })));
  expect(native.save).toHaveBeenCalledWith({ enabled: true });
  await ui.unmount();
});

test("picking Gemini clears the DeepSeek model so the phone uses the Gemini default", async () => {
  const ui = await render(<ResponderPage back={jest.fn()} />);
  await ui.findByText(t("responderEnabled"));
  await act(async () => fireEvent.press(ui.getByText("Gemini")));
  expect(native.save).toHaveBeenCalledWith({ provider: "gemini", model: "" });
  await ui.unmount();
});

test("a new key goes to the phone's store and is never shown again", async () => {
  const ui = await render(<ResponderPage back={jest.fn()} />);
  await ui.findByText(t("responderEnabled"));
  const input = ui.getByPlaceholderText(t("responderApiKeySaved", { hint: "a1b2" }));
  await act(async () => fireEvent.changeText(input, "sk-prueba-1234"));
  await act(async () => fireEvent(input, "submitEditing"));
  expect(native.save).toHaveBeenCalledWith({ apiKey: "sk-prueba-1234" });
  expect(ui.queryByDisplayValue("sk-prueba-1234")).toBeNull();
  await ui.unmount();
});

test("Trying sends the sample message and shows the reply the engine writes", async () => {
  native.test.mockResolvedValue({ ok: true, reply: "Claro! Netflix 3.50 USDT.", error: "", silent: false });
  const ui = await render(<ResponderPage back={jest.fn()} />);
  await ui.findByText(t("responderEnabled"));
  await act(async () => fireEvent.press(ui.getByText(t("responderTest"))));
  expect(native.test).toHaveBeenCalledWith("Hola, precio de Netflix?");
  expect(await ui.findByText("Claro! Netflix 3.50 USDT.")).toBeVisible();
  await ui.unmount();
});

test("when the engine fails, the page says why and shows no reply", async () => {
  native.test.mockResolvedValue({ ok: false, reply: "", error: "sin API key", silent: false });
  const ui = await render(<ResponderPage back={jest.fn()} />);
  await ui.findByText(t("responderEnabled"));
  await act(async () => fireEvent.press(ui.getByText(t("responderTest"))));
  expect(await ui.findByText(t("responderFailed", { error: "sin API key" }))).toBeVisible();
  await ui.unmount();
});

test("without notification access the page offers to open Android's setting", async () => {
  native.config.mockResolvedValue({ ...CONFIG, listener: false });
  const ui = await render(<ResponderPage back={jest.fn()} />);
  expect(await ui.findByText(t("responderListenerOff"))).toBeVisible();
  // The section title and the row both carry the name: the row is the one that opens Android's setting.
  await act(async () => fireEvent.press(ui.getAllByText(t("responderListener"))[1]));
  expect(native.openNotificationAccess).toHaveBeenCalledTimes(1);
  await ui.unmount();
});
