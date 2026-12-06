# neoVerity

**Verity JE** 的非官方 NeoForge 1.21.1 移植版——一个住进你 Minecraft 世界的 AI 伙伴：在聊天栏与语音中与你对话、记住你们的交流，并在天数推移后慢慢变成别的东西。

> Verity 的原始内容、代码与素材归 **ThatMob / Varmite** 所有。本仓库只包含社区移植部分，见[许可](#许可)。

## 功能

- AI 伙伴：持久对话记忆、六种对话后端（OpenAI、Groq、OpenRouter、Mistral、Gemini 与本地 **Ollama**）、语音合成（TTS）与按住说话的语音识别。
- 剧情线：首次进世界的神秘盒子、业力条，以及可配置天数后的恶魔形态。
- 真会照亮世界的手电筒、唱片、隐藏结构、十个成就，以及可选的“真实黑暗”。
- 游戏内配置界面（YACL）、8 种语言、一键本地 AI 安装。

## 环境要求

| 组件 | 版本 |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.248 及以上（编译目标 21.1.265） |
| Java | 21 |
| GeckoLib | 4.7+（必需） |
| YetAnotherConfigLib | 3.7+（仅客户端） |

## 安装

1. 为 Minecraft 1.21.1 安装 NeoForge。
2. 将 GeckoLib 4.x 与 YACL 3.x 放入 `mods/`。
3. 将 `verity-6.1.0.jar` 放入 `mods/`——可从 [Releases](../../releases) 下载，或自行构建。
4. 启动一次游戏，生成 `config/verity-common.toml`。

## 构建

```bash
./gradlew build       # -> build/libs/verity-6.1.0.jar
./gradlew runClient   # 开发客户端
./gradlew runServer   # 开发用专用服务器
```

首次构建需要联网下载 NeoForge、Minecraft 与 langchain4j。Windows 使用 `gradlew.bat`。每次 push 与 pull request 也会触发 GitHub Actions 构建，并把 jar 作为 artifact 上传。

## 配置

打开 **模组 → Verity JE → 配置**（YACL），或编辑 `config/verity-common.toml`。配置注册为 COMMON，专用服务器在 tick 中需要读取剧情与击杀开关。API Key、模型、音色与端点均可在界面中设置；**Local AI Setup (Ollama)** 按钮会安装 Ollama 并下载一个小模型。

## 命令

| 命令 | 权限 | 用途 |
| --- | --- | --- |
| `/changekarma <0-20>` | 管理员 | 设置世界业力 |
| `/verityface <variant>` | 管理员 | 强制切换表情（Tab 可补全） |
| `/recoververity` | 玩家 | 找回丢失的 Verity（1 小时冷却） |
| `/clear_history` | 管理员 | 清空本世界的 AI 对话记忆 |

## 许可

本仓库的移植部分采用 **GNU 通用公共许可证 v3.0（GPL-3.0）**，详见 [LICENSE](LICENSE)。

Verity JE 的原始代码、素材与商标归 ThatMob / Varmite 所有，本项目不对其重新授权。本移植版为非官方、无关联作品。

## 致谢

- **ThatMob / Varmite** —— 原版模组与全部原创素材。
- **Kulisajii（苦力酸菌）** —— 本仓库的反编译、移植与维护。
- GeckoLib、YetAnotherConfigLib、langchain4j、sherpa-onnx 等依赖库。
