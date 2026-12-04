# 欢迎来到 neoVerity

> **在此之前，你必须得了解我们的协议许可。**

neoVerity 是 **Verity JE** 的 NeoForge 1.21.1 移植版。Verity 是一个把名为 **Verity™** 的
AI 伙伴带进你的 Minecraft 世界的模组。本仓库的代码由原作者 1.20.1 / 1.12.2 版本的产物反编译
后，针对新版 NeoForge API 重新实现，并经过人工通读、修复与整理。

---

## 协议许可（ARR，保留所有权利）

本仓库**不是** Verity 的官方发行、分支或续作，且**不授予任何开源许可**（All Rights Reserved）。

以下四条是本仓库维护者的完整且唯一声明：

> 版权归属原作者所有，我无权代理其面开发与进一步移植，仅对本仓库负责任。
>
> 对本仓库 fork 与 git 代表你/你们同意并知晓了其风险。
>
> 严格拒绝任何的商业活动开发目的，仅做个人游玩与学习使用。
>
> 如果你下载其移植产物代表你已了解其违反了ARR协议。
>
> **Kulisajii（苦力酸菌 · kulisaiji@gmail.com）声明于 2026 年**

由此产生的直接结论：本仓库不发布任何已编译 jar，CI 也不上传构建产物。你可以为自己
的单人存档在本地构建，但不得再分发。

完整版协议见 [LICENSE](LICENSE)。

---

## 模组内容

- 在聊天栏与语音（TTS）中说话的 AI 伙伴，并记住与你的对话。
- 剧情线：首次进入世界时出现**盒子**，Verity 从中现身，业力条记录你对它的态度，达到配置
  的天数后它会转变成**恶魔形态**（若被恶魔杀死，可能把你踢出服务器）。
- **手电筒**（真的能照亮世界）、**唱片**、基于结构生成的隐藏地点，以及十个成就。
- “真实黑暗”：只有光源才提供照明，可开关。

## 移植版状态

本仓库已做完整审查，修复的行为问题包括：AI 记忆未初始化（此前每条消息都会
`IllegalStateException`）、AI 工具读取了一个从未被赋值的实体字段（导致
`change_expression` / `teleport_to_player` / `play_sound` 永远回答“我不在世界上”）、
配置被注册成 CLIENT（专用服务器在 Verity 第一次 tick 时崩溃）、数据包目录仍使用 1.20
的旧名字（成就与结构从未被加载）、`mixins.verity.json` 漏注册两个 mixin（手电筒光照
实际是死代码）。

已知限制（保留而不隐藏）：

- 剧情状态（`hasSpawned`、当前 Verity 实例、业力计时）是静态字段，因此以单人游戏为主。
  专用服务器停止时会重置，但不支持多条剧情并行。
- 内置语音模型（`sherpa-model.zip`、`tts/piper.zip`）让 jar 增大约 130 MB，首次使用时
  解压到 `config/verity/`。
- 仍有少量游戏内台词是硬编码英文字符串，未走语言文件。
- API Key 存在与存档无关的 common 配置中；服务器上所有客户端与服务端需配置一致。
- 客户端表现已用真实 1.21.1 客户端启动验证：标题界面、配置界面、本地语音引擎均可正常初始化。

### 与原版的最终比对

以 1.20.1 原版 `verity-6.0.0.jar`（CurseForge file 9300987）为参照做最终校验：

- `assets/verity` 下 313 个资源文件逐字节一致；其余 11 个（`sounds.json`、`lang/en_us.json`、
  动画/geo/mesh 与物品模型 JSON）只是排版不同，归一化后 JSON 差异为空。
- `sounds.json`、`lang/en_us.json`、`prompts/verity.xml`、全部 9 个成就 JSON、3 个结构 NBT
  均与原版一致。原版 jar 内不含任何 `.yml`/`.yaml` 文件，其唯一的 AI 提示词/配置资源是
  `prompts/verity.xml`，与移植版逐字节一致。
- 1.20 的数据目录（`advancements/`、`structures/`、`tags/items`）就是 1.21 下
  `advancement/`、`structure/`、`tags/item` 中的同一批文件。
- 类清单已与原版逐项比对，恐怖向内容全部保留：窗外剪影、环形距离刷恶魔、第二天的世界清场、
  物品被烧/炸/仙人掌毁掉时的 “DO NOT DO THAT” 反应、恶魔凝视后转为猎杀、哀求对话，以及
  “你把我一个人丢下” 的弃养剧情（本轮补回，改用真实业力值而非原版私有计数器）。
- 早期移植缺失的两个 AI 动作 `blast_monsters`、`place_torch` 已补回。
- 语音识别（STT）按原版 `TTSHandler.transcribeAudio` 重新核对：原版的 multipart `prompt`
  （“Verity, Minecraft, player, entity, helper, companion”）与 `temperature` 字段、
  `audio/transcriptions` 的 URL 拼接、以及把 Whisper 误听纠正为 “Verity” 的 `sanitizeTranscript`
  均已补回。另有一处仅存在于移植版自身的缺陷：`SherpaBridge` 把 sherpa builder 的 setter
  查在配置类上（实际声明在 `Builder`），导致 `createRecognizer`/`createTts` 永远返回 null、
  本地语音识别与本地语音合成静默失效；现已改为按接收者类型解析。实测“内置 Piper 音色合成
  → 重采样 16 kHz PCM → 内置 tiny.en 识别”可正确转写回文本。原版的“闷音”低通滤镜与 Cartesia TTS 供应商
  也已补回，并按原版区分 Kokoro/Groq/Cartesia 三套合成请求。物品工具重新对外暴露为
  `give_item`：与上游逐字节一致的系统提示词要求模型调用 `give_item`，而早期移植只注册了
  `drop_item`，导致“给我一个火把”这类请求找不到可调用的工具。

### 本地 AI（Ollama）子系统

6.1 可以让 Verity 的"大脑"完全跑在玩家自己的电脑上，本子系统已整套移植：`ollama/`
（运行时检测与启动、模型目录与能力探测、压缩包解压、安装器、安装状态机）、
`client/gui/OllamaProgressHud`、`OllamaSetupScreen`、`OllamaUninstallScreen`、标题界面的
`TitleScreenMixin` 署名按钮，以及 AI 设置页顶部的"Local AI Setup (Ollama)"入口。首次使用时
会自动启动 Ollama、判断已安装模型是否支持工具调用与思考、按提示词长度计算上下文窗口，
并预热模型，避免第一次回复卡顿。

`LLMBuilder` 按原版重写为六供应商结构（Ollama、OpenAI、Gemini、Groq、OpenRouter、Mistral）；
`AiAPI` 现在填满 `prompts/verity.xml` 的全部 11 个占位符（含 `FIRST_FACE`、`DEMON_LOOSE`、
`WORLD_CONTEXT`、`PERMANENT_MEMORIES`），并补回原版的 `[face]` / `[sound:...]` 内联指令处理
与对话历史裁剪。

开发环境从 `build/classes` 加载模组，拿不到 JarJar 内嵌的库，`runClient`/`runServer` 原先会
报 `NoClassDefFoundError: dev/langchain4j/...`。新增的 `stageDevLibraries` 任务会把 jar 内嵌的
库与打包的 sherpa 引擎暂存到 classes 目录，让开发运行与发布 jar 的类路径一致。

## 环境要求

| 组件 | 版本 |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.248 及以上（编译目标 21.1.265） |
| Java | 21 |
| GeckoLib | 4.7+（必需） |
| YetAnotherConfigLib (YACL) | 3.7+（仅客户端，配置界面需要） |

## 从源码构建

```bash
./gradlew build        # -> build/libs/verity-<version>.jar（仅本地使用）
./gradlew runClient    # 开发客户端
./gradlew runServer    # 开发用专用服务器
```

首次构建需要联网下载 NeoForge、Minecraft 与 langchain4j 依赖。Windows 使用 `gradlew.bat`。

## 安装

1. 为 Minecraft 1.21.1 安装 NeoForge 21.1.248+。
2. 把 GeckoLib 4.x 与 YACL 3.x 放入 `mods/`。
3. 构建本模组并把产物放入 `mods/`。
4. 启动一次，会在配置目录生成 `config/verity-common.toml`。

## 配置

所有选项位于 `config/verity-common.toml`，也可在游戏内 **模组 → Verity JE → 配置**（YACL
界面）修改。配置被特意注册为 **COMMON**：专用服务器在 tick 中会读取天数、业力与击杀开关。

| 分区 | 键 | 说明 |
| --- | --- | --- |
| `GeneralSettings` | `dayCount`、`canCrash`、`playVideo`、`requireVerity`、`trueDarkness` | 剧情节奏、死亡踢出、开场影片、称呼要求、黑暗模式 |
| `GeneralSettings` | `killEntities`、`killWildlife`、`killVillagers`、`clearPeacefulMobs` | 击杀开关，`killEntities` 为总开关 |
| `GeneralSettings` | `showKarma`、`immersiveMode` | 业力条、隐藏全部 UI 与聊天 |
| `AISettings` | `aiProvider`、`aiModelPreset`、`useCustomAiModel`、`aiModel`、`aiEndpoint`、`apiKey`、`aiThink` | 对话后端与模型 |
| `VoiceSettings` | `useTTS`、`ttsProvider`、`ttsEndpoint`、`ttsApiKey`、`ttsLanguage`、`voice`、`endpointVoice`、`kokoroVoice`、`kokoroModel` | 语音合成 |
| `SpeechSettings` | `sttProvider`、`groqKey`、`sttEndpoint`、`sttModel` | 语音识别（按住说话） |
| `Custom` | `colorHue`、`customName`、`customPersonality` | 外观与人设 |
| `AdvancedSettings` | `devMode` | AI 详细日志 |

`aiProvider` 支持 `OPENAI`、`GROQ`、`OPENROUTER`、`MISTRAL`、`GEMINI`、`OLLAMA`。
OpenAI 兼容端点必须带 API 版本路径（`/v1`），模组内的默认值已包含。使用 `OLLAMA` 时还需
`useCustomAiModel = true`，并在 `aiModel` 填入已下载的模型 tag。

## 命令

| 命令 | 权限 | 用途 |
| --- | --- | --- |
| `/changekarma <0-20>` | 管理员 | 直接设置世界业力 |
| `/verityface <variant>` | 管理员 | 强制切换表情（Tab 可补全变体名） |
| `/recoververity` | 玩家 | 找回丢失的 Verity（1 小时冷却，按服务器进程计） |
| `/clear_history` | 管理员 | 清空本世界的 AI 对话记忆 |

## 目录结构

```
src/main/java/varmite/verity/
  Verity.java               入口与注册顺序
  VerityConfig.java         COMMON 配置
  entity/verity/            伙伴本体（球体物理、剧情推进、渲染）
  entity/demon/             恶魔形态、AI 目标、可攀爬寻路
  entity/veritybox/         盒子实体
  entity/llm/               langchain4j 集成：AiAPI、AiManager、工具、记忆存储
  entity/AI/                sherpa-onnx 反射桥（可选）
  event/                    游戏事件、存档数据、生成调度
  environment/              注册表（物品、方块、音效）、mixin、手电筒逻辑
  client/                   HUD、按键、麦克风、动态光源、开场影片
  types/                    提供方/模型/语音枚举
src/main/resources/
  assets/verity/            模型、贴图、音效、语言文件、内置语音模型
  data/verity/              成就、唱片、结构生成
  data/minecraft/tags/      唱片标签
```

## 参与贡献

Bug、建议与疑问请使用对应的 issue 模板；Pull Request 请按
`PULL_REQUEST_TEMPLATE.md` 填写，并说明测试方式（任何影响玩法的改动都需要
`./gradlew build` 与 `./gradlew runServer`）。

## 致谢

- **ThatMob / Varmite** —— 原版 Verity 模组与全部原创素材。
- **Kulisajii（苦力酸菌）** —— 本仓库的反编译、移植与维护。
- GeckoLib、YetAnotherConfigLib、langchain4j、sherpa-onnx 等依赖库。

Verity™ 及一切原创内容归各自权利人所有。
