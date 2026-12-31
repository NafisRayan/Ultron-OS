# The app

One Kotlin code base for Windows, macOS and Linux desktops, the web, Android and iOS. The app is the interface. The PC program (Python, in `../src`) does the work, so start that first.

Commands are run in this folder. On Windows use `.\gradlew`, elsewhere `./gradlew`. A JDK is needed (17 or newer).

| Target | Command | Needs |
|---|---|---|
| Web | `gradlew :shared:installWeb` | Nothing more. The PC program then shows it at `http://127.0.0.1:8000/` |
| Desktop, run | `gradlew :shared:run` | Nothing more |
| Desktop, installer | `gradlew :shared:packageDistributionForCurrentOS` | Makes an installer for the system you build on |
| Android | `gradlew :androidApp:assembleDebug` | An Android SDK. Set `ANDROID_HOME`, or `sdk.dir` in `local.properties`. Without it, Android is left out of the build |
| Android, signed release | `gradlew :androidApp:assembleRelease` | The above, plus `androidApp/keystore.properties` (storeFile, storePassword, keyAlias, keyPassword). Without it, the release APK is unsigned |
| iOS | Open `iosApp/iosApp.xcodeproj` in Xcode and choose your team | A Mac with Xcode |
| Tests | `gradlew :shared:jvmTest` | Pictures of every screen are saved in `shared/build/screens` |

The grid of tools loads its photos from images.unsplash.com, as JARVIS does. It sends no key and nothing about you. Without internet it draws its own pictures. In the browser, letters and emoji that the app's fonts lack come from fonts.gstatic.com.

If the web build says that `yarn.lock` changed, run `gradlew kotlinWasmUpgradeYarnLock` once.

## Connecting

- **On the PC**, the app finds the program by itself. Set `ASSISTANT_URL` to use another address.
- **On a phone**, install Tailscale on both devices. On the PC open Control, then Phone, and make a code and scan it, or copy the address and key into the app. Plain `http` is refused, because the key would be readable.
- **Without the PC**, a phone can chat with your own AI key. Tools, data and voice need the PC.

## Name

The product name comes from `../product.json`. The iOS name is also in the Xcode project, as `INFOPLIST_KEY_CFBundleDisplayName`.
