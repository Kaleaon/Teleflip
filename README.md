<p align="center">
  <img src="teleflip-logo.png" width="160" height="160" alt="TeleFlip Logo" />
</p>

# TeleFlip 📱

A native Telegram client designed for Android flip phones, feature phones, and physical keypad devices (Schok Classic, Cat S22 Flip, Kyocera DuraXV, Sonim XP3/XP5, Xiaomi Qin, and similar Android Go / AOSP devices).

Built directly on official Telegram **TDLib** (Telegram Database Library) using Android NDK native binaries for maximum performance, minimal battery drain, and full MTProto protocol compliance.

---

See [feature coverage and remaining work](docs/TELEGRAM_FEATURE_PARITY.md) and [SC3218 compatibility](docs/SC3218_COMPATIBILITY.md) for validation limits.

## ✨ Features

- **In-App Web Browser (D-pad)**: Open links from chat messages in-app, or from the chat-list menu ("🌐 Browser"). Scroll mode + link-jump mode (`*` toggles, `1`–`9` jump to links), Reader mode (`5`), text zoom (`1`/`3`), Light mode (`7`, JavaScript off), bookmarks and history from the LSK menu. Falls back to the external browser when the phone has no System WebView.
- **Image Browser (D-pad)**: Browse the pictures on the SD card from the chat-list menu ("🖼 Pictures") — TeleFlip downloads plus the card's DCIM / Pictures / Download folders, 50 rows per page, newest or oldest first from the LSK menu. Center opens a picture in the media viewer; `7`/`9` step to the previous/next picture in the list, staying put at the ends; GIFs animate. The Gallery source needs the photos permission and stays off until it is approved.
- **100% Non-Touch Navigation**: Full support for 5-Way Directional Pad (Up, Down, Left, Right, Center D-Pad action). No cursor emulation or touchscreen required.
- **Physical 12-Key Multi-Tap Text Engine**:
  - Full T9 cycling on physical numeric keys (`2` = a→b→c→2, `9` = w→x→y→z→9, etc.).
  - `#` Key: Mode switching between `Abc` (Capitalized), `abc` (Lowercase), `ABC` (Uppercase), and `123` (Number lock).
  - `*` Key: Symbols & Emoji dialog with D-Pad grid selection.
  - `0` Key: Space insertion.
  - `1` Key: Fast punctuation cycling.
- **Telegram Messaging**:
  - **Native Reply Threading & In-Place Editing**: Quoted reply previews inside message bubbles, live reply/edit context banner above the compose box, and `TdApi.EditMessageText` support.
  - **Keypad Emoji Reactions**: React to any message using `1`–`8` numeric shortcuts (`👍`, `❤️`, `😂`, `🔥`, `🎉`, `🙏`, `😢`, `👀`).
  - **Pinned Chats & Pinned Messages**: Pin/unpin chats (`📌`) and jump directly to pinned messages inside any conversation.
  - **Automatic Draft Persistence**: Unsent T9 message drafts are automatically saved per chat when backing out and restored when reopening the conversation.
  - **Saved Messages & New Chat / Group / Channel Dialog**: Start direct chats by `@username` or `+phone`, open personal **Saved Messages** cloud storage, or create new Groups and Channels.
- **Full-Screen Media Viewer & Playback (`MediaViewerDialog`)**:
  - **Full-Screen Photo Viewer with D-Pad Pan & Zoom**: Press `OK` on any photo to open full-screen view; press `LSK` or `2`/`8` to zoom (`1.0x`–`3.0x`), `D-Pad` to pan across the image, `5` to reset, and `1` to save to device storage.
  - **Inline & Full-Screen Video & Animated GIF Player**: Play video attachments and looping GIFs with `OK` (Play/Pause), `D-Pad Left/Right` (`±5s` seek), and `LSK` (Restart).
  - **Voice Notes & Speed Control**: Record AAC/M4A voice notes with Push-to-Talk (`Call` key or Attach menu) and play back at `1.0x`, `1.5x`, or `2.0x` speed.
  - **GPS Location & Offline Organic Maps Bridge**: Share hardware GPS coordinates or open received locations in Organic Maps / OsmAnd without Google Play Services.
- **Groups, Channels, Polls & Forum Topics**:
  - **Interactive Telegram Polls (`PollDialog`)**: Create anonymous or public multiple-choice polls using T9 input and vote or close polls with `1`–`9` keypad shortcuts.
  - **Group Members & Admin Management**: Inspect group member lists (`👑 Owner`, `🛡️ Admin`, `👤 Member`), promote/demote admins, or remove members.
  - **Forum Topic Threads**: Browse, filter, and create topic threads (`🧵`) in forum-enabled supergroups.
  - **Bot Command Menu**: Browse the commands actually published by each bot, with numbered keypad shortcuts.
- **Organization, Privacy & Closed-Flip Notifications**:
  - **Custom Chat Folders & Archived Chats**: Filter across `All`, `Direct`, `Groups`, `Channels`, `Bots`, `📁 Folders`, and `📦 Archive` tabs using `D-Pad Left/Right`.
  - **End-to-End Encrypted Secret Chats & Self-Destruct Timers**: Start `🔒 Secret Chats` (`TdApi.CreateNewSecretChat`) and configure message self-destruct timers (`Off`, `5s`, `15s`, `30s`, `1m`, `1h`).
  - **Closed-Flip Background Push Service (`TeleFlipNotificationService`)**: Keeps the MTProto connection alive without Google Play Services so incoming messages and voice calls trigger sound/vibration alerts while the flip phone is closed.
  - **Automatic Bug Reports**: Crashes and errors send themselves to the developer over HTTPS (redacted — no chats, phone numbers, or credentials) with no tap needed; the mail composer stays as the manual fallback from Settings ("📧 Send Bug Reports").

---

## 🎮 Keypad Reference Guide

| Key | In Chat List | In Conversation | In Media Viewer | In Text Field | In Browser | In Pictures | In Calls |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **D-Pad Up / Down** | Scroll chat list | Scroll message history | Move between viewer buttons; after * pan photo / volume in video | Move cursor / Scroll | Scroll mode: scroll viewport (Up at top → address bar). Link-jump mode: step to previous / next link. Fullscreen video: volume up / down | Move between pictures | Move between calls or in-call buttons |
| **D-Pad Left / Right** | Cycle Tabs (`All`..`Archive`) | Navigate elements (Right from message focuses Jump to Bottom when visible) | Move between viewer buttons; after * pan photo / seek video ±5s | Commit char / Move cursor | Scroll mode: scroll horizontally. Link-jump mode: step links. Fullscreen video: seek ±5s | — | Switch All / Missed tabs |
| **D-Pad Center (OK)** | Open selected chat | Send / Quick Replies (empty compose) / Open Media / Vote Poll | Press highlighted button; after * zoom photo / play-pause video | Submit | Link-jump mode: open focused link. Address bar focused: Go. Fullscreen video: play / pause | Open picture in viewer | Redial selected call / Press focused in-call button |
| **Left Softkey (LSK)** | Chat Options (New, Pin, Folder, Archive) | Attach / Message Options | Cycle Zoom / Restart Video | Clear / Action | Browser menu (Back, Forward, Reload, Reader mode, Toggle link mode, Light mode, Zoom in/out/reset, Edit address, Add/Remove bookmark, Bookmarks, History, Close); fullscreen video: Restart | Menu (Source, Sort, Refresh) | Call Options; in call: Accept (incoming) / Minimize |
| **Right Softkey (RSK)** | Exit app | Back to Chat List (or Close / Cancel / Return) | Close Viewer | Back | Back (exit fullscreen video, then page history, then close) | Back to Chat List | Back to Chat List; in call: Decline / End Call |
| **Keys 1 – 9** | Quick-open Chat `1`–`9` | Type into compose (T9); `4`/`6` seek focused playing or paused voice note ±5s; `4`/`6`/`9` in-chat search prev/next/clear | `2` Zoom In, `8` Out, `5` Reset photo / Mute video, `1` Save, `7`/`9` Prev/Next picture (from Pictures) | Multi-tap T9 entry | Link-jump mode: jump to link `1`–`9`. Scroll mode: `1` zoom out, `3` zoom in, `5` Reader mode, `7` light mode, `2` page up, `8` page down, `4`/`6`/`9` Find in page prev/next/clear. Fullscreen video: `4`/`6` seek ±5s, `5` mute, `3` speed | — | — |
| **Key 0** | Open Settings | Jump to Bottom (when scrolled up and not typing) or insert space in compose | Restart video | Space / `0` | Jump to top of page; fullscreen video: restart | — | — |
| **Key \*** | Preview focused chat | Symbols & Emoji picker in compose, or quick reaction on focused message | Switch D-pad between buttons and photo/video controls | Symbols & Emoji picker | Toggle link-jump mode (When browsing a page; in the address bar `*` is symbols, as everywhere) | — | Switch All / Missed tabs |
| **Key #** | Jump to next unread chat | Toggle Case Mode (`Abc`/`abc`/`ABC`/`123`) in compose | — | Toggle Case Mode (`Abc`/`abc`/`ABC`/`123`) | Jump to bottom of page | — | Switch All / Missed tabs |
| **Call / Green Button** | Open Calls | Start Call / Voice Recording | — | — | — | — | Redial selected call; answer incoming or return to ongoing call |
| **End Call** | — | — | — | — | — | — | End ongoing call |
| **Headset Hook** | — | — | — | — | — | — | Answer incoming call / End ongoing call |
| **Back Button** | Exit app | Cancel Reply/Edit, Return, or Back to Chat List | Close Viewer | Close dialog / Back | Back (exit fullscreen video, then page history, then close) | Back to Chat List | Back to Chat List |

---

## 🛠️ Building & Verification

Gradle is the CI route (`.github/workflows/ci.yml` runs `./gradlew ktlintCheck detekt lintDebug testDebugUnitTest assembleDebug`).

Release builds minify with R8 (`minifyEnabled true` in `app/build.gradle`, keep-rules in `app/proguard-rules.pro` — the same file the local pipeline uses); the R8 mapping file is archived next to each staged APK.

```bash
# Run Detekt static code analysis
./gradlew detekt

# Run Ktlint formatting verification
./gradlew ktlintCheck

# Run unit tests
./gradlew test

# Build debug APK
./gradlew assembleDebug
```

### Off-Gradle local route (maintainer VM)

Gradle does not run on the maintainer VM — the daemon never accepts connections there, so Gradle is dropped for local work. The local route runs the same checks with the SDK command-line tools directly:

```bash
# Ktlint 1.0.1 is the project gate (the 1.5.0 CLI flags pre-existing
# lines the gate passes, so do not use it to judge a change)
export JAVA_HOME=~/workspace/tools/jdk21/jdk-21.0.13.1+2
java -jar ~/workspace/tools/ktlint/ktlint-1.0.1.jar app/src/main/java/...

# Detekt 1.23.8, with the repo config and baseline (always pass the baseline)
~/workspace/tools/detekt-cli/detekt-cli-1.23.8/bin/detekt-cli \
  --config config/detekt/detekt.yml --baseline config/detekt/baseline.xml \
  --input app/src/main/java/...

# Pure-JUnit tests only (Robolectric suites run on CI, not locally)
~/workspace/teleflip-webview-mcp/verify/run-pure-tests.sh

# Full-app compile + APK: the manual SDK pipeline
# (aapt2 → kotlinc → R8 → zipalign → apksigner) in
# ~/workspace/teleflip-bridge-kit/manual-build/ (build.sh, package.sh).
# package.sh runs R8 (build-tools 35.0.0, R8 8.6.2-dev) with the same
# app/proguard-rules.pro the Gradle release build uses; the mapping file
# is archived next to the APK, and R8=0 falls back to plain d8.
```

The version lives in four places and must be bumped in all of them: `app/build.gradle`, the `aapt2` link flags and the `BuildConfig` heredoc in the manual pipeline's `build.sh`, and the `OUT` name in `package.sh` — then verify the packaged APK's badging (`aapt2 dump badging`) before calling a bump done.

---

## 📄 License

This project is licensed under the [GNU General Public License v3.0](LICENSE).
