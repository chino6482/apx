import { act, fireEvent, render } from "@testing-library/react-native";
import { commandsNative } from "../src/commands/native";
import { t } from "../src/i18n";
import { CommandsPage } from "../src/pages/CommandsPage";

// The phone's commands module (modules/apx-voice, JecCommands), as an Android build with it has it.
jest.mock("../src/commands/native", () => ({
  commandsNative: {
    available: true,
    config: jest.fn(),
    save: jest.fn(async () => undefined),
    test: jest.fn(),
  },
}));

const native = commandsNative as unknown as { config: jest.Mock; save: jest.Mock; test: jest.Mock };

const CONFIG = {
  available: true,
  enabled: true,
  lastText: "",
  lastReply: "",
  lastOk: false,
  lastAt: 0,
};

beforeEach(() => {
  jest.clearAllMocks();
  native.config.mockResolvedValue({ ...CONFIG });
});

test("the page shows the switch and the list of commands, and turning it off is saved on the phone", async () => {
  const ui = await render(<CommandsPage back={jest.fn()} />);
  expect(await ui.findByText(t("commandsEnabled"))).toBeVisible();
  expect(ui.getByText(t("commandsListTitle"))).toBeVisible();
  await act(async () => fireEvent.press(ui.getByRole("switch", { name: t("commandsEnabled") })));
  expect(native.save).toHaveBeenCalledWith({ enabled: false });
  await ui.unmount();
});

test("the try-out box runs a typed command and shows what the phone did", async () => {
  native.test.mockResolvedValue({
    matched: true,
    ok: true,
    command: "Linterna: encender",
    reply: "Linterna encendida.",
  });
  const ui = await render(<CommandsPage back={jest.fn()} />);
  await ui.findByText(t("commandsEnabled"));
  const box = ui.getByLabelText(t("commandsTryTitle"));
  await act(async () => fireEvent.changeText(box, "prende la linterna"));
  await act(async () => fireEvent.press(ui.getByText(t("commandsTryButton"))));
  expect(native.test).toHaveBeenCalledWith("prende la linterna");
  expect(await ui.findByText("Linterna encendida.")).toBeVisible();
  expect(ui.getByText(`${t("commandsDid")} · Linterna: encender`)).toBeVisible();
  await ui.unmount();
});

test("a sentence that is not a command says it goes to the agent as usual", async () => {
  native.test.mockResolvedValue({ matched: false, ok: false, command: "", reply: "" });
  const ui = await render(<CommandsPage back={jest.fn()} />);
  await ui.findByText(t("commandsEnabled"));
  await act(async () => fireEvent.changeText(ui.getByLabelText(t("commandsTryTitle")), "dile a Juan que llegue"));
  await act(async () => fireEvent.press(ui.getByText(t("commandsTryButton"))));
  expect(await ui.findByText(t("commandsNoMatch"))).toBeVisible();
  await ui.unmount();
});

test("without the native module the page says commands need the newer Android app", async () => {
  native.config.mockResolvedValue({ ...CONFIG, available: false, enabled: false });
  const ui = await render(<CommandsPage back={jest.fn()} />);
  expect(await ui.findByText(t("commandsUnavailable"))).toBeVisible();
  await ui.unmount();
});
