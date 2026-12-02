package varmite.verity;

import net.neoforged.neoforge.common.ModConfigSpec;
import varmite.verity.types.AiModelPreset;
import varmite.verity.types.AiProvider;
import varmite.verity.types.KokoroVoice;
import varmite.verity.types.STTProvider;
import varmite.verity.types.TTSLanguage;
import varmite.verity.types.TTSProvider;

/**
 * Verity configuration ({@code config/verity-common.toml}).
 *
 * <p>The layout follows the 6.x design: one explicit provider enum per subsystem plus a
 * free-form endpoint/model instead of the old "one boolean per backend" switches.
 *
 * <p><strong>Why COMMON and not CLIENT:</strong> several options are read by the server
 * while ticking (day count, karma switches, kill switches, AI provider settings). A
 * CLIENT spec is only loaded in a client JVM, so on a dedicated server every
 * {@code .get()} would throw {@code IllegalStateException}. Registering one COMMON spec
 * also avoids the NeoForge pitfall of registering the same spec twice (both copies would
 * fight over the single "loaded" slot).
 */
public final class VerityConfig {
    public static final ModConfigSpec SPEC;

    // ── General ───────────────────────────────────────────────────────────────
    /** In-game days before Verity turns hostile. */
    public static final ModConfigSpec.ConfigValue<Integer> DAY_COUNT;
    /** Allows the demon form to disconnect (kick) the player it kills. */
    public static final ModConfigSpec.BooleanValue CAN_CRASH;
    /** Show the intro video once per client. */
    public static final ModConfigSpec.BooleanValue PLAY_VIDEO;
    /** Require the player to say the configured name before Verity answers in chat. */
    public static final ModConfigSpec.BooleanValue REQUIRE_VERITY;
    /** Force the "true darkness" lightmap so light sources actually matter. */
    public static final ModConfigSpec.BooleanValue TRUE_DARKNESS;
    /** Master switch for the kill switches below. */
    public static final ModConfigSpec.BooleanValue KILL_ENTITIES;
    /** Verity randomly erases passive animals. */
    public static final ModConfigSpec.BooleanValue KILL_WILDLIFE;
    /** Verity erases villagers while hostile. */
    public static final ModConfigSpec.BooleanValue KILL_VILLAGERS;
    /** Clear passive mobs around the player when Verity turns hostile. */
    public static final ModConfigSpec.BooleanValue CLEAR_PEACEFUL_MOBS;
    /** Draw the karma bar next to the hotbar. */
    public static final ModConfigSpec.BooleanValue SHOW_VERITYS_KARMA;
    /** Hide Verity's chat lines and HUD (the mod becomes fully diegetic). */
    public static final ModConfigSpec.BooleanValue IMMERSIVE_MODE;
    /** Verbose AI logging. */
    public static final ModConfigSpec.BooleanValue DEV_MODE;

    // ── AI ────────────────────────────────────────────────────────────────────
    public static final ModConfigSpec.ConfigValue<String> API_KEY;
    /** Overrides the provider default URL when non-empty. */
    public static final ModConfigSpec.ConfigValue<String> AI_ENDPOINT;
    public static final ModConfigSpec.ConfigValue<String> AI_MODEL;
    public static final ModConfigSpec.EnumValue<AiProvider> AI_PROVIDER;
    public static final ModConfigSpec.EnumValue<AiModelPreset> AI_MODEL_PRESET;
    public static final ModConfigSpec.BooleanValue USE_CUSTOM_AI_MODEL;
    public static final ModConfigSpec.BooleanValue AI_THINK;

    // ── Voice (TTS) ───────────────────────────────────────────────────────────
    public static final ModConfigSpec.BooleanValue USE_TTS;
    public static final ModConfigSpec.EnumValue<TTSProvider> TTS_PROVIDER;
    public static final ModConfigSpec.ConfigValue<String> TTS_ENDPOINT;
    public static final ModConfigSpec.ConfigValue<String> TTS_API_KEY;
    public static final ModConfigSpec.EnumValue<TTSLanguage> TTS_LANGUAGE;
    public static final ModConfigSpec.ConfigValue<String> ENDPOINT_VOICE;
    public static final ModConfigSpec.ConfigValue<String> VOICE;
    public static final ModConfigSpec.EnumValue<KokoroVoice> KOKORO_VOICE;
    public static final ModConfigSpec.ConfigValue<String> KOKORO_MODEL;

    // ── Speech (STT) ──────────────────────────────────────────────────────────
    public static final ModConfigSpec.EnumValue<STTProvider> STT_PROVIDER;
    public static final ModConfigSpec.ConfigValue<String> GROQ_KEY;
    public static final ModConfigSpec.ConfigValue<String> STT_ENDPOINT;
    public static final ModConfigSpec.ConfigValue<String> STT_MODEL;

    // ── Custom ────────────────────────────────────────────────────────────────
    /** Hue applied to Verity's texture (0 = untouched, 1..360 select a hue). */
    public static final ModConfigSpec.ConfigValue<Integer> COLOR;
    public static final ModConfigSpec.ConfigValue<String> VERITY_CUSTOM_NAME;
    public static final ModConfigSpec.ConfigValue<String> PERSONALITY;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.push("GeneralSettings");
        DAY_COUNT = builder.comment("In-game days before Verity turns hostile.")
                .defineInRange("dayCount", 5, 1, 1000);
        CAN_CRASH = builder.comment("Allow Verity to disconnect you from the server when the demon kills you.")
                .define("canCrash", true);
        PLAY_VIDEO = builder.comment("Play the intro video once.").define("playVideo", true);
        REQUIRE_VERITY = builder.comment("Require the configured name in every chat sentence to talk to Verity.")
                .define("requireVerity", false);
        TRUE_DARKNESS = builder.comment("Extreme darkness: light sources are the only light.")
                .define("trueDarkness", true);
        KILL_ENTITIES = builder.comment("Master switch for Verity killing entities.")
                .define("killEntities", true);
        KILL_WILDLIFE = builder.comment("Verity randomly erases passive animals.").define("killWildlife", true);
        KILL_VILLAGERS = builder.comment("Verity erases villagers while in the demon form.")
                .define("killVillagers", true);
        CLEAR_PEACEFUL_MOBS = builder.comment("Clear passive mobs around the player when Verity turns hostile (upstream behaviour).")
                .define("clearPeacefulMobs", true);
        SHOW_VERITYS_KARMA = builder.comment("Show the karma bar next to the hotbar.").define("showKarma", true);
        IMMERSIVE_MODE = builder.comment("Hide all Verity UI and chat lines.").define("immersiveMode", false);
        builder.pop();

        builder.push("AISettings");
        API_KEY = builder.comment("API key for providers that need one.").define("apiKey", "");
        AI_ENDPOINT = builder.comment("URL to use for the AI. Leave empty for the provider default.")
                .define("aiEndpoint", "");
        AI_MODEL = builder.comment("Custom model id (used when useCustomAiModel is true, required for Ollama).")
                .define("aiModel", "");
        AI_PROVIDER = builder.comment("The provider used to power the AI.")
                .defineEnum("aiProvider", AiProvider.OPENAI);
        AI_MODEL_PRESET = builder.comment("Model preset used when no custom model is set.")
                .defineEnum("aiModelPreset", AiModelPreset.SMART);
        USE_CUSTOM_AI_MODEL = builder.comment("Use aiModel instead of the Smart/Fast preset.")
                .define("useCustomAiModel", false);
        AI_THINK = builder.comment("Ask the provider for reasoning/thinking output when it supports it.")
                .define("aiThink", true);
        builder.pop();

        builder.push("VoiceSettings");
        USE_TTS = builder.comment("Enable text to speech at all.").define("useTTS", true);
        TTS_PROVIDER = builder.comment("Text to speech backend.").defineEnum("ttsProvider", TTSProvider.NATIVE);
        TTS_ENDPOINT = builder.comment("URL of the TTS server (empty = provider default).")
                .define("ttsEndpoint", "");
        TTS_API_KEY = builder.comment("API key for the endpoint TTS provider.").define("ttsApiKey", "");
        TTS_LANGUAGE = builder.comment("Language Verity speaks with the endpoint provider.")
                .defineEnum("ttsLanguage", TTSLanguage.English);
        ENDPOINT_VOICE = builder.comment("Voice id used by the endpoint/Kokoro provider.")
                .define("endpointVoice", "am_fenrir");
        VOICE = builder.comment("Named voice used by the native provider.").define("voice", "Daniel");
        KOKORO_VOICE = builder.comment("Kokoro voice.").defineEnum("kokoroVoice", KokoroVoice.am_fenrir);
        KOKORO_MODEL = builder.comment("Kokoro model path or id (empty = bundled default).")
                .define("kokoroModel", "");
        builder.pop();

        builder.push("SpeechSettings");
        STT_PROVIDER = builder.comment("Speech to text backend.").defineEnum("sttProvider", STTProvider.NATIVE);
        GROQ_KEY = builder.comment("API key used for Groq speech to text.").define("groqKey", "");
        STT_ENDPOINT = builder.comment("Custom endpoint for speech to text.").define("sttEndpoint", "");
        STT_MODEL = builder.comment("Custom model for speech to text.").define("sttModel", "");
        builder.pop();

        builder.push("Custom");
        COLOR = builder.comment("Hue of Verity's texture color (0 = unchanged, 1..360 degrees).")
                .defineInRange("colorHue", 0, 0, 360);
        VERITY_CUSTOM_NAME = builder.comment("Display name for Verity.").define("customName", "Verity");
        PERSONALITY = builder.comment("Extra personality instructions appended to the system prompt.")
                .define("customPersonality", "normal");
        builder.pop();

        builder.push("AdvancedSettings");
        DEV_MODE = builder.comment("Verbose AI/tool logging.").define("devMode", false);
        builder.pop();

        SPEC = builder.build();
    }

    private VerityConfig() {
    }
}
