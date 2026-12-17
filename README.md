# openAiReader

**Summarize** and **Read aloud** for any text on an Android phone, with your own Vercel AI Gateway key. The read-aloud and summary half of [openWisprFlow](../openWisprFlow), split out so that it needs no accessibility service, overlay or other permission that banking apps treat as a threat. The manifest asks only for `INTERNET` and `ACCESS_NETWORK_STATE`.

Text reaches the app only when you hand it over:

- **Selection menu** (`PROCESS_TEXT`): select text, choose **Summarize** or **Read aloud** (in Chrome it may be under ⋮).
- **Share sheet** (`SEND`): share text to **Summarize** or **Read aloud**.
- **Quick Settings tiles**: copy text, pull down Quick Settings, tap **Summarize** or **Read aloud**. The pop-up reads the clipboard once it has focus, as Android 10+ requires.

The pop-up floats over the current app: a summary by GPT-6 Luna Fast (`openai/gpt-6-luna-fast`), read aloud sentence by sentence with `google/gemini-3.8-flash-lite-tts`, with Copy and Close.

## Build and install (signed release)

Requires JDK 17 and the Android SDK (platform 35); Android 13+ on the phone.

1. Create a keystore once, in this folder (it is git-ignored):

   ```bash
   keytool -genkeypair -v -keystore my-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias summarizer
   ```

2. `cp keystore.properties.example keystore.properties` and fill in the passwords (or export `READER_KEYSTORE_FILE`, `READER_KEYSTORE_PASSWORD`, `READER_KEY_ALIAS`, `READER_KEY_PASSWORD`).

3. Build and install:

   ```bash
   ./gradlew assembleRelease
   adb install -r --user 0 app/build/outputs/apk/release/app-release.apk
   ```

   `--user 0` keeps it out of Samsung's Dual Apps profile, where a plain `adb install` also puts a copy.

   An install signed with a different key (for example a debug build) must be removed first: `adb uninstall app.openwisprreader`.

4. Open openAiReader, paste your [AI Gateway API key](https://vercel.com/docs/ai-gateway/authentication-and-byok), **Save**, **Test**.

5. Add the tiles: in openAiReader, tap **Add Summarize** and **Add Read aloud** (Quick Settings tiles card) and confirm. Or pull down Quick Settings fully, tap the pencil (edit), and drag them into the active tiles.
