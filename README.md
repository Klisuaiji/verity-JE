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

## Configure

Open **Mods → Verity JE → Config** (YACL) or edit `config/verity-common.toml`. The spec is COMMON so dedicated servers can read story and kill switches while ticking. AI keys, models, voices and endpoints are all exposed in the screen; the **Local AI Setup (Ollama)** button installs Ollama and downloads a small model for you.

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
- **Kulisajii (苦力酸菌)** — decompilation, port and maintenance.
- GeckoLib, YetAnotherConfigLib, langchain4j and sherpa-onnx.
