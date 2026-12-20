package dev.apx.voice

/**
 * What the phone itself answers inside a call: a sentence the phone recognises as one of its own commands (torch,
 * battery, time, alarm, dialer, location…) is taken here instead of going to the agent. `matches` only reads the
 * words (cheap, used to wait for the sentence to settle); `run` performs it and answers aloud.
 */
class LocalHook(val matches: (String) -> Boolean, val run: (String) -> Boolean)
