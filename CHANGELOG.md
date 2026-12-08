# Changelog

All notable changes to this port. Commit hashes refer to this repository; issues found in the original mod are noted where the port had to behave differently.

## 6.1.0 — unreleased

### Added

- **Translatable config screen.** Every YACL label, tooltip and enum entry now resolves through `Component.translatable` (`verity.configuration.*`, `verity.config.*`, `verity.enum.*`) with fallback keys for untranslated locales, instead of the original's hard-coded English. Complete `zh_cn`, `zh_tw` and `zh_hk` sets. (`7f15070`, `37516bb`)
- **Advancement diagnostics in Developer Mode.** On joining a world the client logs how many advancements the server loaded, and then how many reached the client's advancement tree and whether each node carries a `display` — enough to tell a broken data pack from a broken icon from a visibility rule. (`7e8d276`)

### Fixed

- **Verity's body texture was washed out.** All sixteen `textures/entity/<variant>.png` files had lost their colour (HLS lightness 0.92, saturation 1.0 — a near-white cream) while the matching `textures/item/<variant>.png` and `preview.png` still held the intended 57° yellow at lightness 0.51. Alpha masks were byte-identical, so the entity textures now reuse the item colours and Verity is yellow again. (`6d43f6b`)
- **The advancement tab rendered empty** ("这里好像什么都没有……"). All ten files still used the 1.20.1 item form `{"item": ...}`, but 1.21 parses `DisplayInfo` with the item stack codec, which requires `{"id": ...}`. Every `display` failed to decode, so the server logged ten advancements while the client received only four display-less progress entries and had nothing to build a tab from. Icons now use `id`; titles and descriptions use `advancements.verity.<name>.title/.description` rather than hard-coded English, and `badday` / `threedays` got their missing keys in all four languages. (`7e8d276`)
- Local speech: sherpa builder setters resolved on the `Builder`, transcript sanitising and STT multipart fields restored. (`35716af`)
- The `give_item` tool call in the default system prompt now resolves instead of naming a tool that does not exist. (`cb09745`)
- Singleplayer crash in the abandonment tracker. (`435862b`)
- AI requests and config saving, as found during in-game testing; config UI rebuilt to match the original layout. (`abccf1f`)
- Assorted issues from the review pass. (`26be423`)

### Changed

- **The offline voice model moved out of the jar.** `en_US-ryan-medium` is fetched once (≈65 MB) into `verity/voice/piper.zip` on first use, unpacked next to it and reused; until it arrives Verity is silent, and a failed fetch retries on the next launch. `-Dverity.voicePackUrl=` points the download at a mirror. This drops the jar from 304 MB to 184 MB. (`6d43f6b`)
- **The bundled Chinese voice is gone.** `zh_CN-huayan-medium` (56 MB, 16 kHz, noticeably muffled) is no longer shipped; Chinese replies need a cloud voice. `TTS Language` keeps `Chinese` because it is still the locale for Groq / Cartesia — the offline voice simply speaks English.
- **German removed from `TTS Language`.** It was never backed by a bundled local voice, so the option only selected a locale for the cloud providers. Remaining values are English and Chinese; a config still set to `German` falls back to the default instead of failing. (`7e8d276`)

### Build

- `gradlew build` no longer needs an external init script. (`4d3ee53`)

## 6.0.0

Initial NeoForge 1.21.1 port of Verity JE 6.0.0 on a single main branch, built against NeoForge 21.1.265. (`0fecbda`)

### Added

- Legal notice and GPL-3.0 licensing, with the original authorship of the code, assets and content credited to ThatMob / Varmite. (`e19a360`)
- Code comments across the ported classes. (`26be423`, `060d36e`)

### Changed

- Code blocks cleaned up and the tree reformatted. (`26be423`, `060d36e`)
- READMEs simplified; releases are built and the jar uploaded by CI. (`e19a360`)

## Notes

- `TTS Language` only affects the cloud providers (Groq, Kokoro, Cartesia). The local voice picks its engine from the script of the text.
- The local voice degrades to silence, not a crash, when the optional sherpa-onnx jar is absent.
