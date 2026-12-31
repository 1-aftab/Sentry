# The upgrade test

One run answers the question a unit test cannot: **does 2.0.1 install over 2.0.0 — and 2.0.0 over
1.9.0 — on a real phone and keep everything that was there, and does the plan filter work when a real
notification arrives?**

It runs on an Android 15 emulator, on the runner, with:

- **the fake chat app** (`fakechat/`) — it is installed as `com.whatsapp`, posts real
  MessagingStyle notifications with a working reply button, and writes down every reply it receives.
  Sentry cannot tell it from WhatsApp;
- **the stand-in Gemini** (`mock.py`) — answers `http://10.0.2.2:8080` in the shape the app expects,
  and writes down what it was asked.

Nothing real is contacted and no key is needed.

## Running it

From the Actions tab: **Upgrade test on an emulator → Run workflow.** It takes about forty minutes
and leaves its log, the prompts and any screenshots as an artifact called `upgrade-test`.

The same run also commits its log back to the branch as `e2e/last-run.md` (and any screenshots to
`e2e/shots/`), because artifacts are the first thing to break when the account is over its storage
quota. Read that file if the artifact will not download.

Locally, with a device or emulator connected and the three APKs in `e2e/`:

```bash
python3 e2e/mock.py &          # the stand-in Gemini
python3 e2e/run.py             # the test itself
```

`old.apk` (1.9.0), `mid.apk` (2.0.0), `new.apk` (2.0.1) and `wa.apk` are built by the workflow. If you build them by hand, the
debug builds must lose `applicationIdSuffix` or they install beside the real app instead of over it.

## What it proves

| Check | Why it matters |
| --- | --- |
| 1.9.0 installs, starts, answers a message, keeps records | the starting point is real |
| 2.0.0 installs over it and reports version 2.0.0 / code 14 | the first update is real |
| 2.0.1 installs over 2.0.0 and reports version 2.0.1 / code 15 | the second update is real, and its code is higher |
| records, chat memory, database version 4, hourly limit, name, holding line all survive both | the updates keep the user's data |
| the plan filter is on to start with | a new setting must not start itself off |
| a drafted plan is not sent, the chat gets one holding line, the question reaches the owner | the whole point of the filter |
| a second plan while one is waiting sends no second line | one question, one line |
| with the filter off the same draft is sent | the switch really switches |
| with Ask me off nothing is sent and the owner is told | no guessing, no silence |
| the plan filter is reachable from the Replies tab, and lists the built-in phrases | the new screen is wired in |
| "Stop drafting when I reply" is gone from the AI replies page | a reverted control must not linger |
| the live feed says why | the owner can see what happened |
| the answer typed on the Replies tab reaches the chat exactly once | answering once is the promise |
| the settings have five groups, each with its rows | the new navigation is complete |
| Replies → Controls lists every feature with a switch | one place for all of them |
| a switch turned off there changes it for everyone | the switch really decides |
| one app's switch is saved for that app alone, survives a restart, and can be handed back | the app layer works |
| the app page opens its own switches | the layer is reachable |
| nothing crashed, the app is still running | no regression along the way |

The run ends with `ALL PASSED (n checks)` or a list of what failed, and the failing line carries
the screen and the database rows it saw.
