# neoVerity

Unofficial NeoForge 1.21.1 port of **Verity JE** — an AI companion that lives in your Minecraft world, talks in chat and out loud, remembers your conversations, and slowly turns into something else.

> Original Verity content, code and assets belong to **ThatMob / Varmite**. This repository contains only the community port; see [License](#license).

## Features

- AI companion with persistent conversation memory, six chat backends (OpenAI, Groq, OpenRouter, Mistral, Gemini and local **Ollama**), text-to-speech and push-to-talk speech recognition.
- Story arc: a mysterious box on first join, a karma bar, and a demon form after a configurable number of days.
- A flashlight that really lights the world, a music disc, secret structures, ten advancements and optional "true darkness".
- In-game config screen (YACL), 8 languages, one-click local AI setup.

## Requirements

| Component | Version |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.248+ (built against 21.1.265) |
| Java | 21 |
| GeckoLib | 4.7+ (required) |
| YetAnotherConfigLib | 3.7+ (client only) |

## Install

1. Install NeoForge for Minecraft 1.21.1.
2. Put GeckoLib 4.x and YACL 3.x in `mods/`.
3. Put `verity-6.1.0.jar` in `mods/` — download it from [Releases](../../releases) or build it yourself.
4. Start the game once to generate `config/verity-common.toml`.

## Build

```bash
./gradlew build       # -> build/libs/verity-6.1.0.jar
./gradlew runClient   # dev client
./gradlew runServer   # dev dedicated server
```

The first build needs internet for NeoForge, Minecraft and langchain4j. On Windows use `gradlew.bat`. Every push and pull request also runs a GitHub Actions build and uploads the jar as an artifact.

See [CHANGELOG.md](CHANGELOG.md) for what changed between ports and which commit each fix came from.

## Configure

Open **Mods → Verity JE → Config** (YACL) or edit `config/verity-common.toml`. The spec is COMMON so dedicated servers can read story and kill switches while ticking. AI keys, models, voices and endpoints are all exposed in the screen; the **Local AI Setup (Ollama)** button installs Ollama and downloads a small model for you.

## Voice

`Text To Speech Provider = Local (Offline)` synthesises on your own machine with the Piper `en_US-ryan-medium` voice. The model is **not** in the jar: the first time the voice is used it downloads a ~65 MB pack into `verity/voice/piper.zip`, unpacks it to `verity/voice/engine` and reuses it from there, so later launches are silent-free of network traffic. Until the download finishes Verity simply stays quiet, and a failed download is retried on the next launch.

Move the whole `verity/voice` folder to another machine to avoid the download again. `-Dverity.voicePackUrl=<url>` overrides the source, which is how a self-hosted mirror or the CI test points at its own copy.

The offline voice speaks English. Chinese replies need a cloud voice (`TTS Language = 中文` is what tells Groq / Cartesia which locale to use) — there is no bundled Chinese model any more.

Local synthesis uses the optional sherpa-onnx engine. When that jar is missing the mod degrades to silence instead of crashing, and `Developer Mode` runs one voice self-test at startup that logs the model path, the sample rate and a sample synthesis, which is the fastest way to diagnose a silent voice.

## Localisation

The YACL config screen is driven by translation keys (`verity.configuration.*`, `verity.config.*`, `verity.enum.*`), so it follows the game language instead of hard-coding English like the original UI does. Complete `en_us` and `zh_cn`/`zh_tw`/`zh_hk` sets ship in `assets/verity/lang`; the remaining languages fall back to `en_us` for keys they do not define yet.

## Commands

| Command | Permission | Effect |
| --- | --- | --- |
| `/changekarma <0-20>` | operator | Set world karma |
| `/verityface <variant>` | operator | Force an expression (Tab completes variants) |
| `/recoververity` | player | Re-spawn a lost Verity (1 h cooldown) |
| `/clear_history` | operator | Clear the world's AI chat memory |

## License

The porting work in this repository is licensed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE).

Original Verity JE code, assets and trademarks remain the property of ThatMob / Varmite and are **not** relicensed by this project. This is an unofficial, non-affiliated port.

## Credits

- **ThatMob / Varmite** — original mod and all original assets.
- **Kulisajii** — decompilation, port and maintenance.
- GeckoLib, YetAnotherConfigLib, langchain4j and sherpa-onnx.
