# Welcome to neoVerity

> **Before anything else, you must understand our license.**

neoVerity is the NeoForge 1.21.1 port of **Verity JE**, a Minecraft mod that puts an
AI-driven companion named **Verity™** into your world. The port was produced by
decompiling the original 1.20.1/1.12.2 sources and re-implementing them against the
modern NeoForge API, then reviewed and repaired by hand.

---

## License and legal notice (All Rights Reserved)

This repository is **not** an official release, fork or continuation of Verity. It is
published **without any open-source license** — All Rights Reserved.

The following four points are the complete and authoritative statement of the
repository owner. Nothing else in this document extends, relaxes or replaces them.

> 版权归属原作者所有，我无权代理其面开发与进一步移植，仅对本仓库负责任。
>
> 对本仓库 fork 与 git 代表你/你们同意并知晓了其风险。
>
> 严格拒绝任何的商业活动开发目的，仅做个人游玩与学习使用。
>
> 如果你下载其移植产物代表你已了解其违反了ARR协议。
>
> **Kulisajii（苦力酸菌 · kulisaiji@gmail.com）声明于 2026 年**

English rendering of the same four points (translation only, the Chinese text above
prevails):

1. Copyright belongs to the original author. The maintainer does not represent the
   original author, is not authorised to develop or port the mod on their behalf, and
   is responsible **only for this repository**.
2. Forking this repository or cloning it with git means you/your organisation
   acknowledge and accept the risks involved.
3. Any commercial use or commercial development purpose is strictly refused. Personal
   play and study only.
4. If you download any compiled port artifact, you acknowledge that doing so violates
   the All Rights Reserved license.

Consequences that follow from point 4: no compiled jar is published by this repository
and the CI does not upload artifacts. Build it locally for your own single-player
world; do not redistribute it.

See [LICENSE](LICENSE) for the long form.

---

## What this mod does

- An AI companion that talks in chat and out loud (text-to-speech), with persistent
  memory of your conversations.
- A story arc: a mysterious **Box** appears on your first join, Verity comes out of it,
  a karma bar tracks how you treat it, and after a configurable number of in-game days
  the companion turns into the **demon form** — which may disconnect you if it kills
  you.
- A **flashlight** that actually lights the world (server-placed light blocks plus a
  client-side lightmap boost), a **music disc**, a **structures**-based secret, and
  ten advancements.
- "True darkness": light sources are the only light, configurable.

## Status of this port

The port has been reviewed end to end. Behavioural fixes landed in this repository
include: AI memory initialisation (the assistant previously failed on every message
with `IllegalStateException`), the AI tool state (tools referred to an entity field
that was never assigned, so `change_expression`/`teleport_to_player`/`play_sound`
always answered "I am not in the world"), the mod config being registered as CLIENT
(which crashed a dedicated server on the first Verity tick), the datapack directories
still using 1.20 names (advancements and structures were never loaded), and two mixins
missing from `mixins.verity.json` (the flashlight lighting was dead code).

Known limitations, kept intentionally rather than hidden:

- Story state (`hasSpawned`, the tracked Verity instance, karma timers) is static and
  therefore single-player oriented. A dedicated server hosting several worlds resets
  it on server stop, but simultaneous storylines are not supported.
- The bundled speech models (`sherpa-model.zip`, `tts/piper.zip`) add ~130 MB to the
  jar. They are extracted to `config/verity/` on first use.
- A few in-game lines are still hard-coded English strings instead of translation keys.
- API keys are stored in the world-agnostic common config; on a server, every client
  and the server must agree on the AI configuration.
- Client-side rendering (GeckoLib models, HUD, config screen, voice playback) is
  verified by compilation, by the resource comparison below, and by booting the mod in
  a real 1.21.1 client (title screen, config screens, local speech engine).

### Verification against the original release

The 1.20.1 original (`verity-6.0.0.jar`, CurseForge file 9300987) was downloaded and
used as the reference for the final pass:

- 313 resource files under `assets/verity` are byte-for-byte identical; the 11 files
  that differ (`sounds.json`, `lang/en_us.json`, the animation/geo/mesh and item model
  JSONs) are only reformatted — a normalised JSON diff is empty.
- `sounds.json`, `lang/en_us.json`, `prompts/verity.xml`, all nine advancement JSONs
  and the three structure NBTs match the original. The original jar contains no
  `.yml`/`.yaml` file at all — its only AI prompt/config resource is
  `prompts/verity.xml`, which is byte-identical here.
- The 1.20 data directories (`advancements/`, `structures/`, `tags/items`) are the
  same files under their 1.21 names (`advancement/`, `structure/`, `tags/item`).
- The original class inventory was compared against this port. Everything horror
  related is present: the window silhouette, the ring-distance demon spawn, the
  day-2 world sweep, the "don't do that" item-destruction reactions (fire, explosion,
  cactus), the demon stare/hunt transformation, the pleading dialogue, and the
  "you left me alone" abandonment scene (restored in this pass, now driven by the real
  karma value instead of the original's private counter).
- Two AI actions that were missing from the earlier port, `blast_monsters` and
  `place_torch`, are restored.
- Speech to text was re-checked against the original's `TTSHandler.transcribeAudio`.
  The port was missing three of its details, all restored: the multipart `prompt`
  ("Verity, Minecraft, player, entity, helper, companion") and `temperature` fields,
  the `audio/transcriptions` URL join, and `sanitizeTranscript`, which repairs the
  names Whisper mishears ("varity"/"verify" → "Verity"). A second bug was port-only:
  `SherpaBridge` looked the sherpa builder setters up on the config class instead of
  the `Builder`, so `createRecognizer`/`createTts` always returned null and both
  local STT and local TTS silently fell back to "no audio". The bridge now resolves
  every setter against its receiver; a round trip (bundled Piper voice → 16 kHz PCM
  → bundled `tiny.en`) transcribes back correctly.

### Local AI (Ollama) subsystem

The 6.1 release can run Verity's brain entirely on your own machine. The whole
subsystem is ported: `ollama/` (runtime detection and launch, model catalog and
capability probing, archive extraction, installer, setup state machine),
`client/gui/OllamaProgressHud`, `OllamaSetupScreen`, `OllamaUninstallScreen`, the
`TitleScreenMixin` credit button, and the "Local AI Setup (Ollama)" entry at the top of
the AI Settings tab. On first use Verity starts Ollama, reports which installed model
can call tools and reason, sizes the context window from the prompt length, and warms
the model up so the first reply is not delayed.

`LLMBuilder` was rewritten to the original's six-provider shape (Ollama, OpenAI,
Gemini, Groq, OpenRouter, Mistral), and `AiAPI` now fills all eleven placeholders of
`prompts/verity.xml` — including `FIRST_FACE`, `DEMON_LOOSE`, `WORLD_CONTEXT` (position,
time, weather, light level, gear, status effects, what you are looking at, nearby
threats, where Verity's body is) and `PERMANENT_MEMORIES` — plus the original's
inline `[face]` / `[sound:...]` directive handling and history pruning.

Dev runs load the mod from `build/classes`, where JarJar's nested libraries are absent,
so `runClient`/`runServer` used to fail with `NoClassDefFoundError:
dev/langchain4j/...`. The `stageDevLibraries` task stages the jar's nested payload and
the bundled sherpa engine into the classes directory, so a dev launch sees exactly what
the shipped jar sees.

## Requirements

| Component | Version |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.248 or newer (compiled against 21.1.265) |
| Java | 21 |
| GeckoLib | 4.7+ (required) |
| YetAnotherConfigLib (YACL) | 3.7+ (client only, required for the config screen) |

## Building from source

```bash
./gradlew build        # -> build/libs/verity-<version>.jar  (local use only)
./gradlew runClient    # dev client
./gradlew runServer    # dev dedicated server (accepts eula automatically in dev)
```

The first build downloads NeoForge, Minecraft and the langchain4j modules; an internet
connection is required. On Windows use `gradlew.bat`.

## Installing

1. Install NeoForge 21.1.248+ for Minecraft 1.21.1.
2. Drop GeckoLib 4.x and YACL 3.x into `mods/`.
3. Build the jar (see above) and put it in `mods/` as well.
4. Launch once. `config/verity-common.toml` is created next to the other configs.

## Configuration

Everything lives in `config/verity-common.toml` and is editable in game through
**Mods → Verity JE → Config** (YACL screen). The spec is registered as **COMMON** on
purpose: the dedicated server reads day count, karma and kill switches while ticking.

| Section | Keys | Meaning |
| --- | --- | --- |
| `GeneralSettings` | `dayCount`, `canCrash`, `playVideo`, `requireVerity`, `trueDarkness` | Story pacing, the "kick on death" behaviour, intro movie, name requirement, darkness mode |
| `GeneralSettings` | `killEntities`, `killWildlife`, `killVillagers`, `clearPeacefulMobs` | Kill switches; `killEntities` is the master switch |
| `GeneralSettings` | `showKarma`, `immersiveMode` | HUD bar, hide all Verity UI/chat |
| `AISettings` | `aiProvider`, `aiModelPreset`, `useCustomAiModel`, `aiModel`, `aiEndpoint`, `apiKey`, `aiThink` | Chat backend and model selection |
| `VoiceSettings` | `useTTS`, `ttsProvider`, `ttsEndpoint`, `ttsApiKey`, `ttsLanguage`, `voice`, `endpointVoice`, `kokoroVoice`, `kokoroModel` | Text to speech |
| `SpeechSettings` | `sttProvider`, `groqKey`, `sttEndpoint`, `sttModel` | Speech to text (push to talk) |
| `Custom` | `colorHue`, `customName`, `customPersonality` | Appearance and persona |
| `AdvancedSettings` | `devMode` | Verbose AI/tool logging |

`aiProvider` accepts `OPENAI`, `GROQ`, `OPENROUTER`, `MISTRAL`, `GEMINI`, `OLLAMA`.
OpenAI-compatible endpoints must include their API version path (`/v1`); the provider
defaults in the mod already do. `OLLAMA` additionally needs `useCustomAiModel = true`
and a downloaded model tag in `aiModel`.

## Commands

| Command | Permission | Purpose |
| --- | --- | --- |
| `/changekarma <0-20>` | operator | Overwrite the world karma value |
| `/verityface <variant>` | operator | Force Verity's expression (tab completion lists variants) |
| `/recoververity` | player | Re-spawn a lost Verity next to you (1 h cooldown, per server session) |
| `/clear_history` | operator | Wipe the world's AI chat memory |

## Repository layout

```
src/main/java/varmite/verity/
  Verity.java               entry point, registration order
  VerityConfig.java         COMMON config spec
  VerityClient.java         client setup, YACL screen
  entity/
    verity/                 the companion (physics-ball entity, progression, rendering)
    demon/                  demon form, goals, climbable path finding
    veritybox/              the box entity
    llm/                    langchain4j integration: AiAPI, AiManager, tools, memory stores
    AI/                     sherpa-onnx bridge (reflection based, optional)
  event/                    game-bus handlers, world save data, spawn scheduling
  environment/              registries (items, blocks, sounds), mixins, flashlight logic
  client/                   HUD, keybinds, microphone, dynamic lights, intro screen
  types/                    provider/model/voice enums
src/main/resources/
  assets/verity/            models, textures, sounds, lang, bundled speech models
  data/verity/              advancements, jukebox songs, worldgen structures
  data/minecraft/tags/      music disc tag
```

## Contributing

Bug reports, ideas and questions are welcome through the issue templates. Pull
requests should fill in `PULL_REQUEST_TEMPLATE.md`, including how the change was
tested (`./gradlew build` plus `./gradlew runServer` for anything gameplay related).

## Credits

- **ThatMob / Varmite** — original Verity mod and all original assets.
- **Kulisajii (苦力酸菌)** — decompilation, porting and maintenance of this repository.
- GeckoLib, YetAnotherConfigLib, langchain4j and sherpa-onnx for the libraries that
  make the port possible.

Verity™ and all original content remain the property of their respective rights
holders.
