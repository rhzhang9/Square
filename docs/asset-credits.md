# Bundled fonts, graphics and player credits

The app packages these notices in [assets/licenses](../app/src/main/assets/licenses/). The [visual asset credits](../app/src/main/assets/licenses/NOTICE-visual-assets.txt) preserve the attributions in the font metadata and Kotlin source headers.

## Fonts

Each file in [res/font](../app/src/main/res/font/) matches the corresponding Google Fonts binary byte for byte. All three use the SIL Open Font License 1.1.

| Local file | Font and upstream distribution | Designer in the font metadata | Bundled licence |
| --- | --- | --- | --- |
| `inter.ttf` | [Inter 4.001](https://github.com/google/fonts/tree/dbfdcd6cf817c18d0ea706577a40d9c490f2d821/ofl/inter) | Rasmus Andersson | [Inter-OFL.txt](../app/src/main/assets/licenses/Inter-OFL.txt) |
| `instrument_serif.ttf` | [Instrument Serif 1.000](https://github.com/google/fonts/tree/a313704ad294d2cf73bba5b12a3ce91464d1e520/ofl/instrumentserif) | Rodrigo Fuenzalida | [InstrumentSerif-OFL.txt](../app/src/main/assets/licenses/InstrumentSerif-OFL.txt) |
| `roboto_flex.ttf` | [Roboto Flex 3.200](https://github.com/google/fonts/tree/ea38d571f5afd617cab890d5e86377c75ced3e99/ofl/robotoflex) | Berlow after Robertson | [RobotoFlex-OFL.txt](../app/src/main/assets/licenses/RobotoFlex-OFL.txt) |

Inter's version field identifies [revision 66647c0bb](https://github.com/rsms/inter/blob/66647c0bbbe41a850d79d9c76fb13add3378940f/LICENSE.txt). Its licence and the font metadata credit the Inter Project Authors in 2016. The [Google Fonts notice](https://github.com/google/fonts/blob/dbfdcd6cf817c18d0ea706577a40d9c490f2d821/ofl/inter/OFL.txt) gives 2020. The app retains both dates.

## Icons and animation

- [Phosphor Icons 2.1.0](https://github.com/phosphor-icons/homepage/releases/tag/v2.1.0) supplies the icons. The path in [wave-square.svg](../app/icon-src/wave-square.svg) matches `SVGs Flat/regular/wave-square.svg` in `phosphor-icons.zip`. The launcher and [app glyph](../app/src/main/java/dev/lelonio/square/ui/components/Wordmark.kt) use that shape. The archive's [MIT licence](../app/src/main/assets/licenses/LICENSE-phosphor-icons.txt) credits Phosphor Icons.
- [Phosphor Icons for Compose Multiplatform 1.0.0](https://github.com/adamglin0/phosphor-icon/blob/V1.0.0/run.main.kts) converts those icons for Compose. Its Maven POM identifies the MIT licence. The [bundled copy](../app/src/main/assets/licenses/LICENSE-phosphor-icon.txt) comes from the [licence added by the project after that tag](https://github.com/adamglin0/phosphor-icon/blob/0b49db8d516f1cc7f6222a2025f8b797dbb3e52f/LICENSE).
- [Rive Android 11.16.3](https://github.com/rive-app/rive-android/blob/11.16.3/LICENSE) renders the animations in [Wrapped stories](../app/src/main/java/dev/lelonio/square/ui/home/WrappedStories.kt). Its [MIT licence](../app/src/main/assets/licenses/LICENSE-rive-android.txt) covers the runtime. Spotify supplies story content at runtime.

## Glass components

The [glass sources](../app/src/main/java/dev/lelonio/square/ui/glass/) include adapted components from Kyant0's [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass/tree/b18eb0ff12c616546a68c72e7d0097f1ab286c87), [Backdrop](https://github.com/Kyant0/backdrop) and [Capsule](https://github.com/Kyant0/Capsule). The file headers record the source paths and changes, including package renames. The app includes the [Apache 2.0 licence](../app/src/main/assets/licenses/LICENSE-backdrop.txt).

The interaction, morph and shader code includes ports from Sebastian Degenaar's [liquid_glass_widgets](https://github.com/sdegenaar/liquid_glass_widgets) and work derived from Tim Lehmann's [liquid_glass_renderer](https://github.com/whynotmake-it/flutter_liquid_glass/tree/main/packages/liquid_glass_renderer). The app includes the [MIT notice for both projects](../app/src/main/assets/licenses/LICENSE-liquid-glass.txt).

## Vendored Spotify engine

The `.cargo_vcs_info.json` files in `native/vendor/librespot-core`, `librespot-connect` and `librespot-playback` all identify [librespot 0.8.0 at d36f9f1](https://github.com/librespot-org/librespot/tree/d36f9f1907e8cc9d68a93f8ebc6b627b1bf7267d). The [bundled MIT licence](../app/src/main/assets/licenses/LICENSE-librespot.txt) reproduces the [licence at that revision](https://github.com/librespot-org/librespot/blob/d36f9f1907e8cc9d68a93f8ebc6b627b1bf7267d/LICENSE), which credits Paul Lietar. The [vendor notes](../native/vendor/README.md) describe Square's patches.
