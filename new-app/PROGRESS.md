# Progress

Last updated: 2026-12-30. Nothing is committed to git.

## Where it stands

| Part | State |
|---|---|
| Security review, feature map, plan (`docs/`) | Done. **The security review waits for the owner's approval** |
| Python features from JARVIS (`src/jarvis`) | Built and tested: 155 tests |
| Security fixes in the OpenUltron copy | Written, checked for syntax only. Nothing in `src/ultron` has been run |
| Kotlin app: desktop | Built and tested. The packaged Windows program starts and loads data |
| Kotlin app: web | Built and checked in a browser at phone and desktop size |
| Kotlin app: iOS | The Kotlin code compiles. The Xcode project was written by hand and never opened: that needs a Mac |
| Kotlin app: Android | Written, **never compiled**. Needs the Android SDK, whose licence the owner must accept |
| Voice, Pilot, agents, connections, phone link in the Kotlin app | Written from the source code, never tried against the real engine |
| Classic interface (React, `/classic`) | Built. Types and 47 tests pass |
| Promotion and telemetry | Removed: list in `CHANGES.md` |

All AI checks used a made-up provider. No real AI provider, mail account, calendar or phone has been connected.

## The interface compared with JARVIS

The Kotlin app follows the current source code of `Project V`, not the older screenshots in its `qa-evidence` folder: the bent wall of photo tiles, the header with clocks, the list of all tools, the moving pill, and the Chat, Data, Settings, guide and setup screens, with the same texts, sizes and colours.

On purpose different:

- Voice and Control take the place of Code Studio in the bottom pill. Settings has one more tab, "This device".
- No passphrase, passkeys, log out, idle lock, push notifications or code execution, because these parts were left out.
- "Default provider" is gone. Provider profiles do the same.
- The pills are more opaque, because Compose cannot blur what is behind them. There is no film grain, and no "grab" mouse pointer.
- Date and time are typed, because a drawn page has no browser date field.
- The tile photos come from images.unsplash.com while the app runs, as in JARVIS. Only the photo's address is sent. Without internet, the app draws its own pictures.
- In the browser, letters that the app's own fonts lack (Bangla, Hindi, Arabic, emoji) come from fonts.gstatic.com. The page policy in `src/jarvis/pages.py` allows only these two outside hosts. Without internet, those letters may be missing in the browser.

## Security review fixes

| Finding | State |
|---|---|
| H1 to H5, key theft, H10, bug bounty off, room speech not logged | Written. The request guard is tested; the rest needs Ultron to run |
| H6 to H9, emergency stop, card numbers (Pilot) | Written, not run |
| H11, clone and update code | Removed |
| Separate keys for each phone with an end date; keys in Windows Credential Manager; a check value in Google sign-in; the version check at PyPI | Not done |

## README pictures

`README.md` shows 31 pictures of the real app, made with example data and a made-up AI (`HANDOVER.md`, last section). Making them showed one fault, now fixed: the free art used `hsl()` colours, which the app drew as black.

## Known gaps

- The 3D humanoid and the live camera are only in Ultron's own window (`/ultron`), which the app links to.
- Prompt library, Ultron's cloud provider settings, the full log and agent tool editing are only in the classic interface.
- As in JARVIS, only the most used words are translated (Bangla, Hindi, Spanish, French, German, Arabic). The rest is English.
- The wake word runs in the Python background program on the PC, not in the app.
- No free video service was found. Video and film tools stay off until a provider with video is added.

## Next

1. The owner approves the security review. Then follow the last section of `HANDOVER.md`.
2. The owner accepts the Android SDK licence. Then build `androidApp` and fix what the compiler finds.
3. Build the iOS app on a Mac.
4. The fixes marked "Not done" above.
