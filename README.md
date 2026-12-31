<div align="center">

<img src="sentry/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png" width="110" alt="Sentry icon">

# Sentry

### You’re busy. Sentry’s got your chats.

Auto-replies that sound like you, plus AI chat and live voice, on your own Gemini key.

[![Release](https://img.shields.io/github/v/release/1-aftab/Sentry?label=release&color=6C4DFF)](https://github.com/1-aftab/Sentry/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/1-aftab/Sentry/total?color=6C4DFF)](https://github.com/1-aftab/Sentry/releases)
![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)
[![License: GPL v3](https://img.shields.io/badge/license-GPLv3-blue)](LICENSE)

**[⬇️ Download the latest APK](https://github.com/1-aftab/Sentry/releases/latest)**

<img src="docs/screenshots/chat.jpg" width="19%" alt="Chat"> <img src="docs/screenshots/replies.jpg" width="19%" alt="Replies"> <img src="docs/screenshots/voice.jpg" width="19%" alt="Voice"> <img src="docs/screenshots/stats.jpg" width="19%" alt="Stats"> <img src="docs/screenshots/settings.jpg" width="19%" alt="Settings">

</div>

## Why Sentry

| | |
|---|---|
| 💬 **Sounds like you** | Your profile, example replies, tone and language |
| 🧠 **Knows your people** | Notes, nicknames, chat summaries and your current status |
| ✋ **Holds back on plans** | Drafts that promise a time, meeting or money are stopped by a filter you can edit |
| 🎚️ **Every switch, your call** | Ten features, each switchable for everyone, for one app, or for one person |
| 🔁 **Has a backup** | Groq, OpenRouter or any OpenAI-compatible service if Gemini fails |
| 🎙️ **Talks too** | AI chat and live voice calls |
| 📊 **Shows its work** | Live feed, daily report and the reason for every skipped message |

Works with WhatsApp and WhatsApp Business. Telegram, Instagram, Messenger, Snapchat and Discord can be switched on. No root or accessibility access needed.

## Get started

1. Download the APK from [Releases](https://github.com/1-aftab/Sentry/releases/latest) and install it.
2. **Settings → AI → Gemini key**: paste a key from [Google AI Studio](https://aistudio.google.com/apikey).
3. **Settings → You → Me**: add your name, profile and example replies.
4. **Replies → Open permissions**: allow notification access and unrestricted battery.
5. **Settings → Replies → People**: exclude anyone Sentry should never answer.
6. **Settings → Replies → Controls**: a switch for every feature, in one place.
7. Tap **Resume**.

> **Android says “Restricted setting”?** Go to Settings → Apps → Sentry → ⋮ → Allow restricted settings.

## Read this before turning it on

- Replies are written as you and **don’t say they are AI**.
- AI can get things wrong, and the plan and secret filters can miss some.
- Automated replies can break an app’s rules and get your account restricted. Discord forbids them on personal accounts.
- Sentry keeps replying while you chat. Tap **Pause** to take over.

## Privacy

No Sentry server, account, ads or analytics. When AI replies are on, the message, sender name, recent chat messages, your profile and examples and, in private chats, saved notes go to **Google’s Gemini API**, and to any backup provider you add when it is asked. Detected codes, passwords and bank details are not sent. Message records are stored encrypted on your phone.

<details>
<summary><b>Troubleshooting</b></summary>

| Problem | Try this |
|---|---|
| No replies | Check Replies is **On** and notification access is granted |
| Stops after a while | Allow unrestricted battery and auto-start |
| “Not answered” | Open **Replies → All recent messages** for the reason, then **Models → Test models** |
| Update won’t install | Android can’t install an older version over a newer one |

Still stuck? [Open an issue](https://github.com/1-aftab/Sentry/issues).

</details>

<details>
<summary><b>Build from source</b></summary>

Needs JDK 21 and the Android SDK.

```bash
git clone https://github.com/1-aftab/Sentry.git
cd Sentry
./gradlew :sentry:assembleDebug
```

Built with Kotlin, Jetpack Compose, OkHttp, Room and Three.js.

</details>

<details>
<summary><b>Releasing (maintainer)</b></summary>

Raise `version_name` and `version_code` in `sentry/version.json`, update the notes, then merge to `main`. GitHub Actions builds and publishes the APK. It needs the `SENTRY_KEYSTORE_BASE64` and `SENTRY_KEYSTORE_PASSWORD` secrets. Keep a private backup of the signing key.

</details>

## License

[GNU GPL v3](LICENSE). Three.js is MIT licensed, and Manrope uses the SIL Open Font License.

Not affiliated with or endorsed by WhatsApp, Meta, Telegram, Snap, Discord or Google.
