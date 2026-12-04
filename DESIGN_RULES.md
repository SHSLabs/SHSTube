# Design Rules — QuickTube

> **Read this file before any UI/UX work in this repository.**
> Adapted from the `ui-android` DESIGN_RULES.md template. Follow [AGENTS.md](AGENTS.md) as well.

## Stack and scope

- Kotlin 2.4.10, AGP 9.3.3; Android Jetpack Compose BOM 2026.02.01.
- The shared design system uses Compose Multiplatform 1.12.2 and Material 3 1.9.0, not Android-only Material 3 Expressive APIs.
- Android minSdk **24**, compileSdk/targetSdk **37**. The reference skill's API-34-minimum expectations **do not apply**. Keep Android APIs compatible with API 24 or gate them in platform code.
- Mode: **extend**. Apply these rules to new or modified UI; existing feature screens are not certified or migrated by the token audit.
- `core:designsystem` is Kotlin Multiplatform for Android and desktop. Theme tokens and bundled fonts belong in `commonMain`; never import `android.*` there. Platform-only behavior belongs in `androidMain` / `desktopMain` behind an interface or `expect` / `actual`.

## Aesthetic anchors

- **Primary: Linear / Vercel.** Stone-50 through stone-950 neutrals, Inter typography, JetBrains Mono metadata, small corner radii, flat outlined surfaces, grid-based spacing, and short functional motion.
- **Only blend override: SHS electric-blue accent hue, `#38BDF8`.** It replaces the primary anchor's monochrome interactive accent, not its typography, spacing, shapes, depth, or motion. Use the approved darker blue for light-theme contrast and related blue foreground/container roles from `Color.kt`; do not introduce another decorative accent.
- Error and compatibility success/warning tokens communicate status, not additional brand accents.
- Dark is the design baseline, with equivalent light-theme functionality and contrast. Keep the existing system-mode and AMOLED options; dark-first does not mean forcing dark mode.

## Active ban patterns

- **No gradients**, including text, backgrounds, decorative brushes, or animated gradients. The compatibility brand brush must remain a `SolidColor`.
- **No emojis** in generated UI, copy, or code comments.
- **No shadows or elevation**: neither shadow nor tonal elevation. Use `QtDepth.Elevation` (zero), `QtDepth.Border` (one-dp outline), and semantic surface/outline roles. No elevation tint.
- **No arbitrary dp, sp, colors, corner radii, fonts, or animation durations outside the token files.** Do not inline `Color(0x...)`, one-off `TextStyle` sizes, or `RoundedCornerShape` values. Use `MaterialTheme.spacing`, `.typography`, `.shapes`, and `.colorScheme`.
- **No buzzwords in code, comments, or copy:** clean, modern, professional, sleek, premium, beautiful, elegant. State the concrete behavior instead.
- No placeholder/filler copy, generic calls to action, decorative blur/glass, infinite decorative motion, springs, or screen-entrance animation. Ask for missing real copy rather than inventing it.
- **Dynamic color is OFF on every platform.** Do not use wallpaper-derived schemes or restore wallpaper providers. `supportsWallpaperColors` stays `false`; the legacy `dynamicColor` and accent arguments cannot override the approved scheme.
- Do not disable minimum interactive size, hide essential content behind system bars, or rely on color alone to communicate state.

## Tokens — single source of truth

| Token | File |
|---|---|
| Light, dark, AMOLED schemes and semantic compatibility colors | `core/designsystem/src/commonMain/kotlin/com/shslabs/shstube/core/designsystem/Color.kt` |
| Typography, Inter / JetBrains Mono families, Jakarta compatibility alias | `core/designsystem/src/commonMain/kotlin/com/shslabs/shstube/core/designsystem/Type.kt` |
| Five shape sizes, outline width and zero elevation | `core/designsystem/src/commonMain/kotlin/com/shslabs/shstube/core/designsystem/Shape.kt` |
| Spacing and `MaterialTheme.spacing` | `core/designsystem/src/commonMain/kotlin/com/shslabs/shstube/core/designsystem/Spacing.kt` |
| Theme wrapper, ripple, solid brand compatibility API, dynamic-color policy | `core/designsystem/src/commonMain/kotlin/com/shslabs/shstube/core/designsystem/Theme.kt` |
| Cross-platform motion durations and easing | `core/designsystem/src/commonMain/kotlin/com/shslabs/shstube/core/designsystem/MotionTokens.kt` |
| Offline font resources | `core/designsystem/src/commonMain/composeResources/font/` |
| Font OFL licenses | `core/designsystem/licenses/` |

- Spacing: **4, 8, 12, 16, 20, 24, 32, 40, 48dp**. All spacing is on the four/eight-dp grid.
- Type sizes: **12, 14, 16, 20, 24, 32, 48sp** (seven distinct sizes). Use Inter 400/500/600; JetBrains Mono 400/500/600 for counts, durations, sizes, URLs, and other metadata. Declare font families only in `Type.kt`.
- Shapes: **4 / 6 / 8 / 10 / 12dp** for extraSmall/small/medium/large/extraLarge. Buttons use medium or smaller. Shape radii and the one-dp outline are not spacing values.
- Motion: project `MotionTokens.Short2` (**100ms**) for state feedback and `Short4` (**200ms**) for layout, with `EaseOutCubic`. Use the project tokens rather than API-dependent Material 3 Expressive tokens. No raw `tween` durations or animations longer than 600ms.
- Every supported Material 3 scheme role is explicit. Text/foreground pairs must meet WCAG AA **4.5:1** and essential UI boundaries **3:1**, in light, dark, and AMOLED modes. Transparent `surfaceTint` deliberately disables tint; `scrim` is an overlay, not a text role.

## Component choices

- **Card variant: OutlinedCard**, with token shapes, a one-dp outline and zero tonal/shadow elevation. Reuse shared `QtCard` APIs as they are brought into compliance; do not migrate unrelated components in token-only work.
- **Press feedback: ripple**, using the theme configuration and primary color. No press scaling or lift.
- **Density: dense**, without shrinking interactive targets.
- **Dark theme: required, dark-first; light parity required.**
- **Dynamic color: off.**
- **Icons: Material Symbols Rounded through `QtIcons`**, with the existing Simple Icons brand marks as the documented content-specific exception. Do not add a new icon pack or mix Material families. Any selected/unselected family convention needs explicit documentation before adoption.

## Accessibility and platform behavior

- Every interactive element has at least a **48dp by 48dp** touch target. Prefer Material components' minimum size or `minimumInteractiveComponentSize()`; do not shrink the hit area to match a small glyph.
- Android is **edge-to-edge**: enable it at the Activity boundary and consume `Scaffold` / `WindowInsets` correctly. Do not hardcode system-bar heights. Keep this Android behavior out of `commonMain`.
- Provide specific **TalkBack labels** for icon-only actions. Decorative icons may use `contentDescription = null` only when the parent supplies the accessible label. Expose selection, progress, and state semantics; avoid duplicate announcements.
- Support font scaling, keyboard/focus navigation on desktop, small phones, and wide windows. Use the repository's adaptive layout helpers, not fixed screen sizes.
- Honor back and predictive back where supported without requiring API 34 at the app's minimum SDK.
- New asynchronous surfaces need meaningful loading, empty, and error states. Verify new UI in both light and dark themes; the token audit does not replace screen or device accessibility checks.

## Verification command

For this token/documentation-only scope, run **only** the design-system Android compile:

```bash
./gradlew :core:designsystem:compileKotlinAndroid --console=plain
```

Also run and print the **Token Audit (T1–T12)** from the reference `skills/ui-android/verification.md`: inspect spacing, calculate WCAG contrast for every foreground/background role pair and UI outline, count type sizes and shapes, and scan the six token files for active bans. Do not treat a compile as a substitute for these checks.

**Detekt status:** no existing Detekt setup was found in repository build files, convention plugins, version catalogs, or properties. Per the requested scope, do **not** add a plugin, `config/detekt/detekt.yml`, or a `detektDesign` task. **T9/T10: WAIVED — no Detekt setup; the user explicitly requested skipping it in this case.** No Detekt success is claimed.

**T11: WAIVED for this follow-up — only the design-system compile was requested; repository-wide `./gradlew lint` is intentionally not run.** No lint success or full-app verification is claimed. Do not run a full app build for this task. Any future UI implementation must receive its own appropriate lint, accessibility, light/dark, and component audit.

## Copy voice

Use concise, specific sentence-case labels. No filler, buzzwords, emoji, or invented branding. If real copy is missing, ask. Token-only maintenance must not change feature screens, navigation, player behavior, or branding strings.

## Adding new tokens

If the required value is missing, **stop and ask the user to extend the theme**. Do not improvise an inline value or blend another anchor. Keep source-compatible APIs where needed without restoring banned visual behavior.

## Credit

Adapted from **unslop by Damir Sokolovsky**, licensed under **Creative Commons Attribution 4.0 International (CC BY 4.0)**: <https://creativecommons.org/licenses/by/4.0/>. Source templates and anchor/audit guidance are in `../references/ui-design-skills/skills/ui-android/`. Changes adapt the guidance for QuickTube's Linear / Vercel anchor with the SHS accent-hue override, minSdk 24, Kotlin Multiplatform, token paths, and explicitly limited verification scope. Font OFL licenses remain separate.
