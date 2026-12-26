# The upgrade test

One run answers the question a unit test cannot: **does 2.0.0 install over 1.9.0 on a real phone
and keep everything that was there, and do the new reply rules work when a real notification
arrives?**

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

Locally, with a device or emulator connected and the three APKs in `e2e/`:

```bash
python3 e2e/mock.py &          # the stand-in Gemini
python3 e2e/run.py             # the test itself
```

`old.apk` (1.9.0), `new.apk` and `wa.apk` are built by the workflow. If you build them by hand, the
debug builds must lose `applicationIdSuffix` or they install beside the real app instead of over it.

## What it proves

| Check | Why it matters |
| --- | --- |
| 1.9.0 installs, starts, answers a message, keeps records | the starting point is real |
| 2.0.0 installs over it, reports version 2.0.0 / code 14 | this is an update, not a second app |
| records, chat memory, database version 4, hourly limit, name, holding line all survive | the update keeps the user's data |
| "Stop drafting when I reply" stays off | a new setting must not switch itself on |
| a plan goes to the owner, with one holding line in the chat's language | Ask me, not a guess |
| the AI's promise is never sent | the whole point of blocking |
| a second plan while one is waiting sends no second line | one question, one line |
| the live feed says why | the owner can see what happened |
| the answer typed on the Replies tab reaches the chat exactly once | answering once is the promise |
| the settings have five groups, each with its rows | the new navigation is complete |
| nothing crashed, the app is still running | no regression along the way |

The run ends with `ALL PASSED (35 checks)` or a list of what failed, and the failing line carries
the screen and the database rows it saw.
