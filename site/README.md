# Sentry's page

A single static page: a slowly moving sky, the orb, and one line under it. No framework, no build
step, no analytics, no API key and no live AI. It never explains how Sentry works and never links the
app's repository.

| File | What it is |
|---|---|
| `index.html` | The page: stars, orb, caption, six lines, the GitHub link, "once more", the sound switch |
| `style.css` | Near-black, one column, the app's typeface and accent |
| `orb.js` | The particle orb and its six moods, using the same shader as `sentry/src/main/assets/orb/orb.html` |
| `three.min.js` | three.js (MIT), the same copy the app uses |

The only link is the GitHub profile, `https://github.com/1-aftab`. Nothing else is linked.

## Hosting on Vercel

1. Push this folder to its own repository, or keep it in this repository.
2. In Vercel: **Add New → Project**, pick the repository, framework preset **Other**,
   build command empty, output directory `site` if the project root is the repository.
3. Every push to `main` becomes the live site; every pull request gets a preview URL.

## Motion and sound

- Nothing plays automatically: the sequence starts on a tap, as the browser requires.
- The typing sound is a soft key click made with Web Audio — no audio files, nothing to download.
  It wakes on the starting tap, plays one click per typed letter (never for a space), and the small
  **sound on / sound off** button remembers the choice in `localStorage`.
- Skipping a line never fires a burst of clicks: the click is capped to one every 24 ms and only
  plays while the letters are appearing one at a time.
- The stars drift slowly, a few of them twinkle, phones get fewer of them, and the sky pauses while
  the tab is hidden.
- `prefers-reduced-motion: reduce` shows every line without typing, keeps the orb still, draws the
  stars once and leaves the sound off.
- If WebGL, canvas or audio is unavailable, the page still shows every line; it only loses the orb,
  the sky or the clicks.
