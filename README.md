<div align="center">

<img src="sentry/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png" width="110" alt="Sentry icon">

# Sentry

**AI auto-replies, chat and live voice for Android, powered by your own Gemini key.**

[![Release](https://img.shields.io/github/v/release/1-aftab/Sentry?label=release&color=6C4DFF)](https://github.com/1-aftab/Sentry/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/1-aftab/Sentry/total?color=6C4DFF)](https://github.com/1-aftab/Sentry/releases)
![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)
[![License: GPL v3](https://img.shields.io/badge/license-GPLv3-blue)](LICENSE)

### [⬇️ Download the latest APK](https://github.com/1-aftab/Sentry/releases/latest)

<img src="docs/screenshots/chat.jpg" width="19%" alt="Chat tab"> <img src="docs/screenshots/replies.jpg" width="19%" alt="Replies tab"> <img src="docs/screenshots/voice.jpg" width="19%" alt="Voice tab"> <img src="docs/screenshots/stats.jpg" width="19%" alt="Stats tab"> <img src="docs/screenshots/settings.jpg" width="19%" alt="Settings">

</div>

## What it does

Sentry reads incoming message notifications and answers them for you through the notification's own quick-reply button. It needs no root and no accessibility access. It also includes an AI chat and a live voice call.

- **Auto-reply** for WhatsApp and WhatsApp Business. Telegram, Instagram, Messenger, Snapchat and Discord can be switched on. Each app has its own page with tone, groups and cooldown.
- **Plan filter.** The AI's drafted reply is checked on the phone. If it promises a meeting, a time or money — "pakka, kal milte hain", "ok done, 6 pm works", "haan bhej dunga paise" — it is not sent. Seven phrases come with it, each can be switched off, and you can add, change and remove your own.
- **Replies in your style.** Write a profile of up to 3,500 characters about yourself, add up to 20 example messages with your replies, and set tone, length, emoji use, humour and language.
- **Backup AI providers.** Add Groq, OpenRouter or any other service with an OpenAI-compatible API. They answer when Gemini is slow, has no quota left or fails.
- **Person profiles.** A note, a nickname, their own tone and language, their own status and their own switches for each person, with names linked across apps by you.
- **Current status** such as "in class till evening", with a preset and an end time. Replies may use it as a fact until it ends.
- **Chat summaries** and **corrections.** Each chat keeps a short summary of what was said, and what you would have said instead becomes an example for next time.
- **Asks you when a fact is missing** instead of asking the other person back, and sends your answer to that chat once. A reply the plan filter stopped comes to you the same way, and the holding line is never repeated while a question is waiting.
- **Judges what a message means,** not single words. Ordinary messages get a reply, sensitive or serious private questions get your own deflection line, and emergencies notify you at once.
- **Flagged sentences.** Write an example sentence and choose what happens when a message means the same.
- **You choose who gets replies:** everyone, except the people and groups on your exclude list.
- **Separate chats.** Every chat has its own memory. Private chats are never used in group replies, and several quick texts get one combined reply.
- **Group chats:** off, only when a message has your name or your @ or continues a recent thread, or always.
- **Pacing:** an optional cooldown per person (VIPs skip it), an hourly limit per chat, and quiet hours. The cooldown and the limit are off by default.
- **Fallback replies** that you write yourself, for when no AI can answer or its reply was not safe to send. You choose the time between two of them in one chat.
- **Live feed** of each message: received, writing, sent or skipped, with the reason, the time it took and which AI was asked.
- **Problem alerts** when a message could not be answered, when Sentry can't see your messages, or when the Gemini key, models or daily quota stop working.
- **AI chat** that can also summarise today's replies. Save, search, pin, rename and delete chats, or turn saving off.
- **Live voice calls** with Gemini.
- **Quick pause** from a home-screen widget, a Quick Settings tile or the notification.
- **Activity records:** today's replies, API requests, failures, flagged and skipped messages, with a countdown to the Gemini quota reset.
- **Daily report** notification at a time you choose, with every record and flagged messages you can mark as reviewed.
- **Knows when to stop:** "ok", "hmm" and "👍" need no reply, and no AI is asked about them.
- **Intro messages** on a person's first message or after a quiet spell. They work without an AI.
- Settings backup, with people and summaries when you choose.

## Install

1. On your phone, open the [latest release](https://github.com/1-aftab/Sentry/releases/latest) and download `Sentry-vX.Y.Z.apk`.
2. Open the file. If Android asks, allow your browser or file manager to install unknown apps.
3. Tap **Install**.

Sentry is not on the Play Store, so Play Protect may show a warning. Only install APKs from this repository's Releases page. Each release lists the file's SHA-256 so you can check it.

| Requirement | |
|---|---|
| Android | 7.0 (API 24) or newer |
| Download size | About 14 MB |
| Gemini API key | Your own, from [Google AI Studio](https://aistudio.google.com/apikey) |
| Internet | Needed for AI replies, chat and voice |

## Setup

1. **Add your key.** Open **Settings → AI → Gemini key** and paste it. **Models → Test models** shows whether it works. Without any key, only the fallback replies work.
2. **Tell it about you.** Under **Settings → You → Me**, add your name, a profile and some example replies.
3. **Allow notification access.** Open **Replies → Open permissions** and grant it. This is what lets Sentry see and answer messages.
4. **Allow unrestricted battery** on the same screen, so Android doesn't stop Sentry in the background. Some brands also need auto-start.
5. **Choose who gets replies.** Sentry replies to everyone, so first add anyone it should never answer under **Settings → Replies → People**. Use the full name shown in the chat.
6. **Turn it on.** Tap **Resume** on the Replies tab.

> **"Restricted setting" message on Android 13 or newer?** Open Android **Settings → Apps → Sentry**, tap **⋮** at the top right, choose **Allow restricted settings**, then grant notification access again.

## Backup AI providers

Gemini always answers first. You can add other services for when it can't:

1. Open **Settings → AI → Backup providers** and tap **Groq**, **OpenRouter** or **Other service**.
2. Paste the key from that service. For another service, also enter its address (it must start with `https://`) and a model name.
3. Tap **Test**. Add more services if you like, and use **Move up** to change their order.

For each message, Sentry asks the next provider as soon as one fails, or when it hasn't answered after 3 seconds. The first valid answer is sent and the others are dropped, so a message never gets two replies. After 10 seconds in total, Sentry stops waiting. A provider whose limit is used up is skipped until the limit resets, and one that keeps failing is skipped for a while.

Backup providers are only used for auto-replies. Chat and voice calls stay on Gemini. Free plans have small limits that change often, so check them on the provider's website.

## Settings

Five short pages: **You** (me, example replies, status, corrections), **Replies** (apps, people, AI replies, intros, stop list, quiet hours and limit, flagged sentences, chat summaries, ask me), **AI** (Gemini key, models, backup providers), **System** (permissions, alerts, report and records, backup, about) and **Advanced** (fallback timing, chat saving, voice, learned Instagram names). Every page is in the search at the top.

## People, status and corrections

- **People** (under **Settings → Replies → People**) is where a person gets a note, a nickname, a tone and a language, a status of their own, and switches that differ from the app's. If the same person writes from two apps, add the other name there. Sentry never links two names by itself.
- **Current status** (under **Settings → You → Current status**) tells Sentry what you are doing today. Replies may state it as a fact, and never turn it into a promise. It ends by itself.
- **Corrections** (in the live feed, "Would have said") keep your own wording. Up to three relevant ones are added to a request as examples. They never send anything.
- **Ask me** sends "let me check and tell you" instead of asking the person back, then waits for you on the Ask me screen.

## Updating

Download the newer APK and open it. Android installs it **over the old version** and keeps your settings, chats and key. **Don't uninstall first**, because uninstalling deletes your data.

Sentry does not update itself. To check for a new version, use **Settings → System → About → Releases on GitHub**, or watch this repository's releases. Older versions stay available on the [Releases page](https://github.com/1-aftab/Sentry/releases), but Android won't install an older version over a newer one.

## If Google retires a Gemini model

Sentry tells you when its models stop working. Open **Settings → AI → Models** and tap **Test models**. If a model is gone, Sentry lists the ones your key can use. Tap one to switch. You don't need a new version of Sentry for this.

## Before you turn it on

- **Sensitive questions get a deflection reply.** This covers things like income, address, relationships or a serious illness. An example is *"Not something I can answer. That's for Aftab."* You can change these lines and your name. Casual questions about family, studies, health or mood get a short normal reply.
- **Sentry should not make up facts about you.** When your profile has no answer, it stays vague or asks back. This works most of the time, but an AI can still guess. The more your profile says, the better.
- **Codes, passwords, and card or bank details get no reply.** Sentry looks for them on your phone, never sends those messages to any AI and does not save their text. The check looks for common patterns, so it can miss some.
- **If no AI can answer, a fallback reply is sent.** But when the answer would confirm a meeting, agree to pay or make a promise, Sentry asks you instead: it sends a short "let me check" line, notifies you and sends your answer to that chat once. A reply that carries a code or account detail is never sent. Each chat gets at most one fallback reply in 30 minutes, which you can change under **Settings → Advanced**. In between you get a notification. If the message looks urgent, you get an alert and no fallback is sent.
- **Your profile can appear in replies.** Leave out anything your contacts should not know.
- **AI replies don't say they are AI.** They are written as if you typed them, so consider telling the people you talk to.
- **AI makes mistakes.** Check the daily activity in **Stats** from time to time.
- **Sentry keeps replying while you chat.** Opening a chat or replying yourself does not stop it. Tap **Pause** on the Replies tab, the widget, the Quick Settings tile or the notification when you want to take over.
- **Two bots can keep answering each other.** If someone you talk to also uses an auto-reply, set an hourly limit under **Rules → Quiet hours and limit**. New installs start with 10 replies an hour in one chat.
- **Automated replies can break an app's rules, and the app may restrict your account.** Discord forbids them on personal accounts and can close the account. Use Sentry at your own risk.
- **Messenger, Snapchat and Discord are new.** Watch the first replies there. Snapchat often hides the message text, and Sentry can't answer those.

## Privacy

- Sentry has no server, account, ads or analytics.
- When AI replies are on, the message, the sender's name, up to 24 recent messages from that chat, your profile and example replies and, in private chats, any notes you saved are sent to **Google's Gemini API** using your key. Chat and voice calls also go to Gemini. Google's terms apply.
- If you add backup providers, the same data goes to them when they are asked for a reply, under their own terms. Without any, nothing is sent to anyone but Google.
- Message records and chat memory stay on your phone. Their text is encrypted, left out of phone backups, and deleted after 30 days by default. You can choose 7 days, 90 days or forever, or delete them at any time.
- People profiles, chat summaries, corrections and the questions waiting for you are encrypted the same way, and the last three are deleted with the records. A status and your switches are ordinary settings.
- A chat summary is written by the AI after a reply. It holds only what was said in that chat, never a code, password or bank detail.
- The backup file holds your settings only. People, summaries and corrections are added when you tick that option, and then the file shows them in readable form.
- In Chat, asking about your messages (such as "summarise today's replies") also sends today's records, with names and texts, to Gemini.
- Your keys, settings and AI chats are in the app's private storage. The keys and chats are left out of Android's own backup, so you need to enter the keys again on a new phone.
- Exported settings files leave out your API keys unless you switch it on. **Don't share a file that includes them.**

| Permission | Why |
|---|---|
| Notification access | Read incoming messages and send quick replies |
| Microphone | Live voice calls |
| Contacts (optional) | Import people into your lists and match saved contacts |
| Notifications | Show status, the Pause button, the daily report and problem alerts |
| Ignore battery optimisation | Keep replies working in the background |
| Internet | Connect to Gemini and the backup providers you add |

## Troubleshooting

| Problem | Try this |
|---|---|
| No replies are sent | Check that Replies says **On**, notification access is granted, and WhatsApp notifications are enabled |
| It stops after a while | Allow unrestricted battery and auto-start. If Replies says it is not connected, turn notification access off and on again |
| One app gets no replies | Open **Replies → All recent messages**. If a new message doesn't change **Last message seen** for that app, the app didn't show a notification Sentry can read |
| "Not answered" notifications | The notification names the reason. **Replies → All recent messages** shows which AI was asked and what went wrong. For the Gemini key, models or quota, use **Settings → AI → Models → Test models** |
| It replied once, then went quiet | Open **Stats → Today**. Every skipped message shows its reason, such as a cooldown or a group message that doesn't mention you |
| Some messages are never answered on Android 15 or newer | Android hides notifications that seem to contain a code, sometimes including ordinary messages with numbers or from unsaved numbers. Stats lists them as skipped. Turning off Android's **Enhanced notifications** stops this, but then every app with notification access can read your OTP codes, and you lose Android's suggested replies |
| "App not installed" when updating | The installed copy came from a different source, or it is a newer version |

Found a bug? [Open an issue](https://github.com/1-aftab/Sentry/issues) with your phone model, Android version and Sentry version.

## Tech used

| | |
|---|---|
| Language | Kotlin 2.3, coroutines and StateFlow |
| Interface | Jetpack Compose, Material 3, Manrope typeface |
| AI | Google Gemini REST API for text, Gemini Live over WebSocket for voice, optional OpenAI-compatible APIs as backup |
| Networking | OkHttp 4 |
| Records | Room database, text encrypted with an Android Keystore key |
| Messaging | Android `NotificationListenerService` and `RemoteInput` |
| Voice orb | Three.js in a WebView |
| Build | Gradle 9.6, Android Gradle Plugin 9.5, JDK 21, compile SDK 37 |
| Releases | GitHub Actions and GitHub Releases |

## Build from source

You need JDK 21 and the Android SDK (Android Studio installs both).

```bash
git clone https://github.com/1-aftab/Sentry.git
cd Sentry
./gradlew :sentry:assembleDebug
```

The APK is written to `sentry/build/outputs/apk/debug/`. It is signed with your own debug key, so it can't be installed over an official release. It installs next to it as **Sentry Debug**.

The debug build also has a **Notification check** app icon. It shows every field of the notifications Sentry supports and whether they have a reply button. It is not part of the released app. Each version has it as a separate pre-release, `v1.8.0-debug` for example.

<details>
<summary><b>Releasing a new version (maintainer)</b></summary>

1. In `sentry/version.json`, raise `version_name` (for example `2.0.1`) **and** `version_code` (`14` → `15`), then update `release_notes` and `changelog`.
2. Merge to `main`.

GitHub Actions builds the APK, checks its version and signature, and publishes it as a new release. Existing releases are never changed or deleted. The APK is attached to the release only, so it uses no Actions artifact storage.

The workflow needs two repository secrets: `SENTRY_KEYSTORE_BASE64` and `SENTRY_KEYSTORE_PASSWORD`. Keep a private backup of the signing key. Without it, no new version can update the installed app. Never commit it.

</details>

## License

[GNU GPL v3](LICENSE). Three.js is MIT licensed and Manrope is under the SIL Open Font License.

Sentry is not affiliated with or endorsed by WhatsApp, Meta, Telegram, Snap, Discord or Google.
