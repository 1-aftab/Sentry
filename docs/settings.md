# Settings before and after 2.0.0

Every setting of 1.9.0 is still here. Nothing was removed: three items moved into **Advanced**, and
three new ones were added. The order below is the order of the settings root.

## Where each setting lives in 2.0.0

| 1.9.0 screen | 2.0.0 group | Page |
|---|---|---|
| Me | You | Me |
| Example replies | You | Example replies |
| Current status | You | Current status |
| Corrections | You | Corrections |
| Apps (and each app's own page) | Replies | Apps |
| People, notes, VIPs, exclude list | Replies | People |
| AI replies, fallback replies | Replies | AI replies |
| Intro messages | Replies | Intro messages |
| Know when to stop | Replies | Know when to stop |
| Quiet hours and limit | Replies | Quiet hours and limit |
| Flagged sentences, deflect lines | Replies | Flagged sentences |
| Chat summaries | Replies | Chat summaries |
| Ask me, holding lines | Replies | Ask me |
| Gemini key | AI | Gemini key |
| Models, voice name | AI / Advanced | Models / Advanced → Voice |
| Backup providers | AI | Backup providers |
| Permissions | System | Permissions |
| Problem alerts, notification sounds | System | Alerts |
| Report, quota and records | System | Report and records |
| Backup | System | Backup |
| About | System | About |
| Time between fallback replies | Advanced | Advanced |
| Save chats | Advanced | Advanced |
| Learned Instagram usernames | Advanced | Advanced |

## Everything that moved into Advanced

- **Time between fallback replies** — was on *AI replies*. Set once, then left alone.
- **Save chats** — was on the chat history screen, reachable only from the Chat tab.
- **Voice name** — was on *Models*.
- **Learned Instagram usernames** — was invisible; now it can be read and cleared.

## New in 2.0.0

- The five groups above, and the Replies tab with the questions waiting for you, the live feed and
  four short links into the settings.

## Changed in 2.0.1

- **Plan filter** (Replies → Plan filter), on by default: the AI's drafted reply is stopped when it
  promises a meeting, a time or money. Seven built-in phrases, each can be switched off, plus your
  own phrases. A stopped reply goes to you through Ask me, and nothing is sent if Ask me is off.
- **Removed again:** "Stop drafting when I reply" and the per-language holding lines. Replies behave
  as they did in 1.9.0 apart from the plan filter, and Ask me sends the one line from
  Replies → Ask me.

## New in 2.1.0 — one switch for every feature

**Replies → Controls** lists everything Sentry does that can be switched off, with one switch each:

| Feature | What the switch stops |
|---|---|
| AI replies | The written reply; your fallback lines answer instead |
| Fallback replies | Your own lines when AI cannot answer |
| Intro messages | The greeting when someone writes first |
| Know when to stop | Answering "ok" and a thumbs up |
| Ask me | Asking you for a missing fact instead of guessing |
| Corrections | Using what you would have said |
| Plan filter | Promising a meeting, a time or money |
| Chat summaries | Giving AI a recap of the chat |
| Status | Telling AI what you are up to |
| Quiet hours | Sending anything in those hours |

The same switch exists at three scopes, and the closest one wins:

- **everyone** — Controls, and the existing screens the switch was already on;
- **one app** — Apps → an app → Every feature;
- **one person** — People → a person → What Sentry does here.

A scope only stores what you took over; everything else follows the layer above, so a change to
"everyone" still reaches everyone who never chose. The switch row says which layer is deciding
("Follows everyone: on", "Off · just for WhatsApp"), and each scope has a "Follow everyone again"
button to hand its choices back.

Codes, passwords, bank details and urgent messages are stopped for everyone and have no switch.

## Settings that did not change

`owner name`, profile and behaviour fields, example replies, all switches of 1.9.0, hourly limit,
quiet hours, group handling per app, cooldowns, VIPs, exclude list, retention, report time, summary
retention, intro lines and quiet hours, stop list, corrections, flagged sentences and the backup file
keep their keys and their values. An update from 1.9.0 preserves all of them.
