package varmite.verity;

import dev.isxander.yacl3.api.ButtonOption;
import dev.isxander.yacl3.api.ConfigCategory;
import dev.isxander.yacl3.api.Option;
import dev.isxander.yacl3.api.OptionDescription;
import dev.isxander.yacl3.api.OptionEventListener;
import dev.isxander.yacl3.api.StateManager;
import dev.isxander.yacl3.api.YetAnotherConfigLib;
import dev.isxander.yacl3.api.controller.DropdownStringControllerBuilder;
import dev.isxander.yacl3.api.controller.EnumControllerBuilder;
import dev.isxander.yacl3.api.controller.IntegerFieldControllerBuilder;
import dev.isxander.yacl3.api.controller.IntegerSliderControllerBuilder;
import dev.isxander.yacl3.api.controller.StringControllerBuilder;
import dev.isxander.yacl3.api.controller.TickBoxControllerBuilder;
import dev.isxander.yacl3.gui.YACLScreen;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.Mth;
import varmite.verity.client.VerityPreviewTexture;
import varmite.verity.client.gui.OllamaSetupScreen;
import varmite.verity.ollama.OllamaApi;
import varmite.verity.ollama.OllamaModels;
import varmite.verity.ollama.OllamaRuntime;
import varmite.verity.ollama.OllamaSetupManager;
import varmite.verity.types.AiModelPreset;
import varmite.verity.types.AiProvider;
import varmite.verity.types.STTProvider;
import varmite.verity.types.TTSLanguage;
import varmite.verity.types.TTSProvider;
import varmite.verity.types.VerityVoice;

import java.util.List;
import java.util.Locale;

/**
 * Configuration screen. Tab names, option order, defaults, tooltips and the conditional
 * AI section (custom-model tick box, Ollama model dropdown, preset selector) mirror the
 * upstream {@code varmite.verity.VerityConfigUI} one to one, so the 1.21.1 port exposes
 * the same configuration surface as Verity 6.1.
 *
 * <p>Every user-visible string is a translation key ({@code verity.configuration.*} for
 * options, {@code verity.config.*} for the screen and tab titles, {@code verity.enum.*}
 * for enum constants). The upstream UI hard-codes English literals, so the English
 * values in {@code en_us.json} reproduce that wording verbatim while every other
 * language is free to translate it.
 */
public class VerityClient {

    /**
     * The screen we last generated. YACL only runs the {@code save} runnable through
     * {@code finishOrSave()}, and with instant state managers every edit is applied
     * immediately, so the screen usually closes with "no pending changes" and the
     * runnable never fires — the .toml stayed untouched (verified: config file mtime
     * never changed while the UI showed the new values). The closing hook below flushes
     * the spec for our own screen only.
     */
    private static Screen lastScreen;

    static {
        NeoForge.EVENT_BUS.addListener((ScreenEvent.Closing event) -> {
            if (event.getScreen() == lastScreen) {
                VerityConfig.SPEC.save();
            }
        });
    }

    private static Component tr(String key) {
        return Component.translatable(key);
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable(key, args);
    }

    /**
     * Enum labels such as {@code OLLAMA} or {@code CARTESIA} are translated when a key is
     * present and fall back to the constant's own name otherwise, so adding an enum value
     * never produces a raw {@code translatable[...]} placeholder in the UI.
     */
    private static Component enumName(Enum<?> value) {
        String key = "verity.enum." + value.getDeclaringClass().getSimpleName().toLowerCase(Locale.ROOT)
                + "." + value.name().toLowerCase(Locale.ROOT);
        return Component.translatableWithFallback(key, value.name());
    }

    private static VerityVoice readVoice() {
        String configured = VerityConfig.VOICE.get();
        if (configured != null && !configured.isBlank()) {
            try {
                return VerityVoice.valueOf(configured.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return VerityVoice.DANIEL;
            }
        }
        return VerityVoice.DANIEL;
    }

    public static Screen createYACLScreen(Screen previousScreen) {
        return createYACLScreen(previousScreen, false);
    }

    /**
     * Changing a setting that gates other options (provider, custom-model toggle) rebuilds
     * the screen, which is how the upstream UI swaps between the preset picker, the free
     * text model field and the Ollama model dropdown.
     */
    private static <T> OptionEventListener<T> refreshAiSettings(Screen previousScreen) {
        return (option, event) -> {
            if (event == OptionEventListener.Event.STATE_CHANGE) {
                Minecraft minecraft = Minecraft.getInstance();
                minecraft.execute(() -> {
                    if (minecraft.screen instanceof YACLScreen screen && screen.pendingChanges()) {
                        screen.finishOrSave();
                    }
                    minecraft.setScreen(createYACLScreen(previousScreen, true));
                });
            }
        };
    }

    private static List<String> detectedOllamaModels() {
        String endpoint = OllamaSetupManager.endpoint();
        List<OllamaApi.InstalledModel> models = OllamaModels.lastKnown(endpoint);
        if (models.isEmpty() && OllamaRuntime.isLocalEndpoint(endpoint)) {
            models = OllamaModels.installed(endpoint, false);
        }
        OllamaModels.refreshAsync(endpoint);
        return models.stream()
                .map(OllamaApi.InstalledModel::name)
                .filter(name -> !name.toLowerCase(Locale.ROOT).contains("embed"))
                .toList();
    }

    private static ConfigCategory createAiCategory(Screen previousScreen) {
        AiProvider provider = VerityConfig.AI_PROVIDER.get();
        boolean customModel = provider.requiresCustomModel() || VerityConfig.USE_CUSTOM_AI_MODEL.get();

        ConfigCategory.Builder category = ConfigCategory.createBuilder()
                .name(tr("verity.config.aiSettings"))
                .option(Option.<AiProvider>createBuilder()
                        .name(tr("verity.configuration.aiProvider"))
                        .description(OptionDescription.of(tr("verity.configuration.aiProvider.tooltip")))
                        .stateManager(StateManager.createInstant(
                                AiProvider.OPENAI, VerityConfig.AI_PROVIDER, VerityConfig.AI_PROVIDER::set))
                        .controller(opt -> EnumControllerBuilder.create(opt)
                                .enumClass(AiProvider.class)
                                .valueFormatter(VerityClient::enumName))
                        .addListener(refreshAiSettings(previousScreen))
                        .build())
                .option(ButtonOption.createBuilder()
                        .name(tr("verity.configuration.localAiSetup"))
                        .text(tr("verity.configuration.localAiSetup.text"))
                        .description(OptionDescription.of(tr("verity.configuration.localAiSetup.tooltip")))
                        .action((screen, option) -> {
                            if (screen.pendingChanges()) {
                                screen.finishOrSave();
                            }
                            Minecraft.getInstance().setScreen(
                                    new OllamaSetupScreen(() -> createYACLScreen(previousScreen, true)));
                        })
                        .build())
                .option(Option.<String>createBuilder()
                        .name(tr("verity.configuration.apiKey"))
                        .description(OptionDescription.of(tr("verity.configuration.apiKey.tooltip")))
                        .binding("", VerityConfig.API_KEY, VerityConfig.API_KEY::set)
                        .controller(StringControllerBuilder::create)
                        .build());

        if (!provider.requiresCustomModel()) {
            category.option(Option.<Boolean>createBuilder()
                    .name(tr("verity.configuration.useCustomAiModel"))
                    .description(OptionDescription.of(tr("verity.configuration.useCustomAiModel.tooltip")))
                    .stateManager(StateManager.createInstant(
                            false, VerityConfig.USE_CUSTOM_AI_MODEL, VerityConfig.USE_CUSTOM_AI_MODEL::set))
                    .controller(TickBoxControllerBuilder::create)
                    .addListener(refreshAiSettings(previousScreen))
                    .build());
        }

        if (provider == AiProvider.OLLAMA) {
            List<String> detected = detectedOllamaModels();
            category.option(Option.<String>createBuilder()
                    .name(tr("verity.configuration.ollamaModel"))
                    .description(OptionDescription.of(
                            detected.isEmpty()
                                    ? tr("verity.configuration.ollamaModel.tooltip.empty")
                                    : tr("verity.configuration.ollamaModel.tooltip.detected",
                                            String.join("\n", detected))))
                    .binding("", VerityConfig.AI_MODEL, VerityConfig.AI_MODEL::set)
                    .controller(opt -> DropdownStringControllerBuilder.create(opt)
                            .values(detected)
                            .allowAnyValue(true)
                            .allowEmptyValue(true))
                    .build());
        } else if (customModel) {
            category.option(Option.<String>createBuilder()
                    .name(provider.requiresCustomModel()
                            ? tr("verity.configuration.ollamaModel")
                            : tr("verity.configuration.customAiModel"))
                    .description(OptionDescription.of(
                            provider.requiresCustomModel()
                                    ? tr("verity.configuration.ollamaModel.tooltip.custom")
                                    : tr("verity.configuration.customAiModel.tooltip", enumName(provider))))
                    .binding("", VerityConfig.AI_MODEL, VerityConfig.AI_MODEL::set)
                    .controller(StringControllerBuilder::create)
                    .build());
        } else {
            category.option(Option.<AiModelPreset>createBuilder()
                    .name(tr("verity.configuration.aiModelPreset"))
                    .description(preset -> OptionDescription.of(
                            preset == AiModelPreset.SMART
                                    ? tr("verity.configuration.aiModelPreset.tooltip.smart",
                                            preset.getModel(provider))
                                    : tr("verity.configuration.aiModelPreset.tooltip.fast",
                                            preset.getModel(provider))))
                    .binding(AiModelPreset.SMART, VerityConfig.AI_MODEL_PRESET, VerityConfig.AI_MODEL_PRESET::set)
                    .controller(opt -> EnumControllerBuilder.create(opt)
                            .enumClass(AiModelPreset.class)
                            .valueFormatter(preset -> preset == AiModelPreset.SMART
                                    ? tr("verity.configuration.aiModelPreset.smart")
                                    : tr("verity.configuration.aiModelPreset.fast")))
                    .build());
        }

        return category
                .option(Option.<Boolean>createBuilder()
                        .name(tr("verity.configuration.thinkingMode"))
                        .description(OptionDescription.of(tr("verity.configuration.thinkingMode.tooltip")))
                        .binding(true, VerityConfig.AI_THINK, VerityConfig.AI_THINK::set)
                        .controller(TickBoxControllerBuilder::create)
                        .build())
                .build();
    }

    private static Screen createYACLScreen(Screen previousScreen, boolean focusAiSettings) {
        Screen screen = YetAnotherConfigLib.createBuilder()
                .title(tr("verity.config.title"))
                .category(ConfigCategory.createBuilder()
                        .name(tr("verity.config.general"))
                        .option(Option.<Boolean>createBuilder()
                                .name(tr("verity.configuration.canCrash"))
                                .description(OptionDescription.of(tr("verity.configuration.canCrash.tooltip")))
                                .binding(true, VerityConfig.CAN_CRASH, VerityConfig.CAN_CRASH::set)
                                .controller(TickBoxControllerBuilder::create)
                                .build())
                        .option(Option.<Boolean>createBuilder()
                                .name(tr("verity.configuration.playVideo"))
                                .description(OptionDescription.of(tr("verity.configuration.playVideo.tooltip")))
                                .binding(true, VerityConfig.PLAY_VIDEO, VerityConfig.PLAY_VIDEO::set)
                                .controller(TickBoxControllerBuilder::create)
                                .build())
                        .option(Option.<Boolean>createBuilder()
                                .name(tr("verity.configuration.requireVerity"))
                                .description(OptionDescription.of(tr("verity.configuration.requireVerity.tooltip")))
                                .binding(false, VerityConfig.REQUIRE_VERITY, VerityConfig.REQUIRE_VERITY::set)
                                .controller(TickBoxControllerBuilder::create)
                                .build())
                        .option(Option.<Boolean>createBuilder()
                                .name(tr("verity.configuration.trueDarkness"))
                                .description(OptionDescription.of(tr("verity.configuration.trueDarkness.tooltip")))
                                .binding(true, VerityConfig.TRUE_DARKNESS, VerityConfig.TRUE_DARKNESS::set)
                                .controller(TickBoxControllerBuilder::create)
                                .build())
                        .option(Option.<Boolean>createBuilder()
                                .name(tr("verity.configuration.killEntities"))
                                .description(OptionDescription.of(tr("verity.configuration.killEntities.tooltip")))
                                .binding(true, VerityConfig.KILL_ENTITIES, VerityConfig.KILL_ENTITIES::set)
                                .controller(TickBoxControllerBuilder::create)
                                .build())
                        .option(Option.<Boolean>createBuilder()
                                .name(tr("verity.configuration.killWildlife"))
                                .description(OptionDescription.of(tr("verity.configuration.killWildlife.tooltip")))
                                .binding(true, VerityConfig.KILL_WILDLIFE, VerityConfig.KILL_WILDLIFE::set)
                                .controller(TickBoxControllerBuilder::create)
                                .build())
                        .option(Option.<Boolean>createBuilder()
                                .name(tr("verity.configuration.killVillagers"))
                                .description(OptionDescription.of(tr("verity.configuration.killVillagers.tooltip")))
                                .binding(true, VerityConfig.KILL_VILLAGERS, VerityConfig.KILL_VILLAGERS::set)
                                .controller(TickBoxControllerBuilder::create)
                                .build())
                        .option(Option.<Boolean>createBuilder()
                                .name(tr("verity.configuration.immersiveMode"))
                                .description(OptionDescription.of(tr("verity.configuration.immersiveMode.tooltip")))
                                .binding(false, VerityConfig.IMMERSIVE_MODE, VerityConfig.IMMERSIVE_MODE::set)
                                .controller(TickBoxControllerBuilder::create)
                                .build())
                        .option(Option.<Integer>createBuilder()
                                .name(tr("verity.configuration.dayCount"))
                                .description(OptionDescription.of(tr("verity.configuration.dayCount.tooltip")))
                                .binding(5, VerityConfig.DAY_COUNT, VerityConfig.DAY_COUNT::set)
                                .controller(opt -> IntegerFieldControllerBuilder.create(opt).min(1).max(100))
                                .build())
                        .build())
                .category(createAiCategory(previousScreen))
                .category(ConfigCategory.createBuilder()
                        .name(tr("verity.config.voice"))
                        .option(Option.<Boolean>createBuilder()
                                .name(tr("verity.configuration.useTts"))
                                .description(OptionDescription.of(tr("verity.configuration.useTts.tooltip")))
                                .binding(true, VerityConfig.USE_TTS, VerityConfig.USE_TTS::set)
                                .controller(TickBoxControllerBuilder::create)
                                .build())
                        .option(Option.<TTSProvider>createBuilder()
                                .name(tr("verity.configuration.ttsProvider"))
                                .description(OptionDescription.of(tr("verity.configuration.ttsProvider.tooltip")))
                                .binding(TTSProvider.LOCAL, VerityConfig.TTS_PROVIDER, VerityConfig.TTS_PROVIDER::set)
                                .controller(opt -> EnumControllerBuilder.create(opt)
                                        .enumClass(TTSProvider.class)
                                        .valueFormatter(VerityClient::enumName))
                                .build())
                        .option(Option.<VerityVoice>createBuilder()
                                .name(tr("verity.configuration.voice"))
                                .description(OptionDescription.of(tr("verity.configuration.voice.tooltip")))
                                .binding(VerityVoice.DANIEL, VerityClient::readVoice,
                                        newValue -> VerityConfig.VOICE.set(newValue.name()))
                                .controller(opt -> EnumControllerBuilder.create(opt)
                                        .enumClass(VerityVoice.class)
                                        .valueFormatter(VerityClient::enumName))
                                .build())
                        .option(Option.<String>createBuilder()
                                .name(tr("verity.configuration.ttsApiKey"))
                                .description(OptionDescription.of(tr("verity.configuration.ttsApiKey.tooltip")))
                                .binding("", VerityConfig.TTS_API_KEY, VerityConfig.TTS_API_KEY::set)
                                .controller(StringControllerBuilder::create)
                                .build())
                        .option(Option.<TTSLanguage>createBuilder()
                                .name(tr("verity.configuration.ttsLanguage"))
                                .description(OptionDescription.of(tr("verity.configuration.ttsLanguage.tooltip")))
                                .binding(TTSLanguage.English,
                                        () -> VerityConfig.TTS_LANGUAGE.get(),
                                        VerityConfig.TTS_LANGUAGE::set)
                                .controller(opt -> EnumControllerBuilder.create(opt)
                                        .enumClass(TTSLanguage.class)
                                        .valueFormatter(VerityClient::enumName))
                                .build())
                        .option(Option.<String>createBuilder()
                                .name(tr("verity.configuration.endpointVoice"))
                                .description(OptionDescription.of(tr("verity.configuration.endpointVoice.tooltip")))
                                .binding("am_fenrir", VerityConfig.ENDPOINT_VOICE, VerityConfig.ENDPOINT_VOICE::set)
                                .controller(StringControllerBuilder::create)
                                .build())
                        .build())
                .category(ConfigCategory.createBuilder()
                        .name(tr("verity.config.speechRecognition"))
                        .option(Option.<STTProvider>createBuilder()
                                .name(tr("verity.configuration.sttProvider"))
                                .description(OptionDescription.of(tr("verity.configuration.sttProvider.tooltip")))
                                .binding(STTProvider.NATIVE, VerityConfig.STT_PROVIDER, VerityConfig.STT_PROVIDER::set)
                                .controller(opt -> EnumControllerBuilder.create(opt)
                                        .enumClass(STTProvider.class)
                                        .valueFormatter(VerityClient::enumName))
                                .build())
                        .option(Option.<String>createBuilder()
                                .name(tr("verity.configuration.groqKey"))
                                .description(OptionDescription.of(tr("verity.configuration.groqKey.tooltip")))
                                .binding("", VerityConfig.GROQ_KEY, VerityConfig.GROQ_KEY::set)
                                .controller(StringControllerBuilder::create)
                                .build())
                        .build())
                .category(ConfigCategory.createBuilder()
                        .name(tr("verity.config.customization"))
                        .option(Option.<Integer>createBuilder()
                                .name(tr("verity.configuration.color"))
                                .description(OptionDescription.createBuilder()
                                        .text(tr("verity.configuration.color.tooltip"))
                                        .image(VerityPreviewTexture.id(), 100, 100)
                                        .build())
                                .binding(0, VerityConfig.COLOR, VerityConfig.COLOR::set)
                                .controller(opt -> IntegerSliderControllerBuilder.create(opt)
                                        .range(0, 360)
                                        .step(1)
                                        .formatValue(value -> {
                                            VerityPreviewTexture.applyHue(value);
                                            if (value == 0) {
                                                return tr("verity.configuration.color.default");
                                            }
                                            int rgb = Mth.hsvToRgb(value / 360.0F, 1.0F, 1.0F);
                                            return Component.literal("██ " + value)
                                                    .withStyle(Style.EMPTY.withColor(rgb));
                                        }))
                                .build())
                        .option(Option.<String>createBuilder()
                                .name(tr("verity.configuration.customName"))
                                .description(OptionDescription.of(tr("verity.configuration.customName.tooltip")))
                                .binding("Verity", VerityConfig.VERITY_CUSTOM_NAME, VerityConfig.VERITY_CUSTOM_NAME::set)
                                .controller(StringControllerBuilder::create)
                                .build())
                        .option(Option.<String>createBuilder()
                                .name(tr("verity.configuration.personality"))
                                .description(OptionDescription.of(tr("verity.configuration.personality.tooltip")))
                                .binding("", VerityConfig.PERSONALITY, VerityConfig.PERSONALITY::set)
                                .controller(StringControllerBuilder::create)
                                .build())
                        .build())
                .category(ConfigCategory.createBuilder()
                        .name(tr("verity.config.advanced"))
                        .option(Option.<Boolean>createBuilder()
                                .name(tr("verity.configuration.devMode"))
                                .description(OptionDescription.of(tr("verity.configuration.devMode.tooltip")))
                                .binding(false, VerityConfig.DEV_MODE, VerityConfig.DEV_MODE::set)
                                .controller(TickBoxControllerBuilder::create)
                                .build())
                        .option(Option.<String>createBuilder()
                                .name(tr("verity.configuration.aiUrl"))
                                .description(OptionDescription.of(tr("verity.configuration.aiUrl.tooltip")))
                                .binding("", VerityConfig.AI_ENDPOINT, VerityConfig.AI_ENDPOINT::set)
                                .controller(StringControllerBuilder::create)
                                .build())
                        .option(Option.<String>createBuilder()
                                .name(tr("verity.configuration.ttsEndpoint"))
                                .description(OptionDescription.of(tr("verity.configuration.ttsEndpoint.tooltip")))
                                .binding("", VerityConfig.TTS_ENDPOINT, VerityConfig.TTS_ENDPOINT::set)
                                .controller(StringControllerBuilder::create)
                                .build())
                        .option(Option.<String>createBuilder()
                                .name(tr("verity.configuration.sttEndpoint"))
                                .description(OptionDescription.of(tr("verity.configuration.sttEndpoint.tooltip")))
                                .binding("", VerityConfig.STT_ENDPOINT, VerityConfig.STT_ENDPOINT::set)
                                .controller(StringControllerBuilder::create)
                                .build())
                        .option(Option.<String>createBuilder()
                                .name(tr("verity.configuration.kokoroModel"))
                                .description(OptionDescription.of(tr("verity.configuration.kokoroModel.tooltip")))
                                .binding("", VerityConfig.KOKORO_MODEL, VerityConfig.KOKORO_MODEL::set)
                                .controller(StringControllerBuilder::create)
                                .build())
                        .build())
                .save(() -> VerityConfig.SPEC.save())
                .screenInit(yacl -> {
                    if (focusAiSettings) {
                        yacl.tabNavigationBar.selectTab(1, false);
                    }
                })
                .build()
                .generateScreen(previousScreen);
        lastScreen = screen;
        return screen;
    }
}
