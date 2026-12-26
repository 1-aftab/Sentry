# Sentry's page

A single static page: the orb, and one line under it. No framework, no build step, no analytics,
no API key and no live AI. It never explains how Sentry works and never links the app's repository.

| File | What it is |
|---|---|
| `index.html` | The page: orb, caption, six lines, links, "once more" |
| `style.css` | Near-black, one column, the app's typeface and accent |
| `orb.js` | The particle orb and its six moods, using the same shader as `sentry/src/main/assets/orb/orb.html` |
| `three.min.js` | three.js (MIT), the same copy the app uses |

## Before hosting

1. Open `index.html` and replace `YOUR_HANDLE` in `INSTAGRAM` with your Instagram handle.
2. The GitHub link is already `https://github.com/1-aftab`.

## Hosting on Vercel

1. Push this folder to its own repository, or keep it in this repository.
2. In Vercel: **Add New → Project**, pick the repository, framework preset **Other**,
   build command empty, output directory `site` if the project root is the repository.
3. Every push to `main` becomes the live site; every pull request gets a preview URL.

## Motion and sound

- Nothing plays automatically: the sequence starts on a tap, as the browser requires.
- `prefers-reduced-motion: reduce` shows every line without typing and keeps the orb still.
- There is no audio anywhere on this page, by design.
