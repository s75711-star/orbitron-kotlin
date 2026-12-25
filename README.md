# Orbitron (Kotlin/JS for Chrome & Mobile)

Interactive gravity music playground rewritten in **Kotlin** using Kotlin/JS so you can edit it in **Android Studio** and run it directly in **Chrome (desktop and mobile)**.

## Project Structure

- `build.gradle.kts` / `settings.gradle.kts` — Gradle Kotlin Multiplatform (JS IR target)
- `src/jsMain/kotlin/orbitron/OrbitModels.kt` — Data classes for planets, stars, harmonic gates, ripples, and simulation state
- `src/jsMain/kotlin/orbitron/OrbitAudio.kt` — Procedural Web Audio API synthesizer (5 scales, 4 timbres, reverb, stereo ping-pong delay)
- `src/jsMain/kotlin/orbitron/Main.kt` — Orbital physics, slingshot preview, Canvas 2D renderer, touch/pointer handling, presets, and URL sharing
- `src/jsMain/resources/index.html` — Responsive mobile-ready HTML shell
- `src/jsMain/resources/styles.css` — Dark-observatory styling with `100dvh` and responsive breakpoints

## How to Open in Android Studio

1. Open **Android Studio**.
2. Choose **File > Open...** and select `orbitron-kotlin`.
3. Wait for Gradle Sync to finish (it will download the Kotlin/JS plugin and generate the JS target).

## How to Run in Chrome (Desktop)

From Android Studio's **Terminal** (or PowerShell in this folder):

```powershell
gradle jsBrowserDevelopmentRun
```

Or build a static bundle to deploy anywhere (GitHub Pages, Netlify, Cloudflare Pages, or a local server):

```powershell
gradle jsBrowserDistribution
```

Output is written to:
`build/dist/js/productionExecutable/`

## How to Run on Mobile Chrome

1. Build the static bundle (`gradle jsBrowserDistribution`).
2. Serve `build/dist/js/productionExecutable` on your local network:
   ```powershell
   python -m http.server 8000 --bind 0.0.0.0 --directory build/dist/js/productionExecutable
   ```
3. On your phone (same Wi-Fi), open `http://<your-pc-ip>:8000` in **Chrome**.
   *(Touch/pointer events use `touch-action: none` and `setPointerCapture` so dragging to slingshot works smoothly on mobile.)*

> **Tip:** The original pure HTML/CSS/JS version is still intact at `../orbitron/` if you want to compare or open it instantly without running Gradle.
