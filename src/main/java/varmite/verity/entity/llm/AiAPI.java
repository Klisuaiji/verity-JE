/*
 * Ported from Verity 6.1 (Forge 1.20.1) to NeoForge 1.21.1.
 *
 * 6.1 replaced the hand-rolled JSON/HTTP AI client with langchain4j:
 *   - the model is built by LLMBuilder from the AI_PROVIDER config enum
 *   - world interaction happens through @Tool methods on {@link Tools}
 *   - conversation history lives in a MessageWindowChatMemory backed by
 *     MinecraftChatMemoryStore
 *   - the system prompt is an XML template (/prompts/verity.xml)
 *
 * Porting notes:
 *   - SRG names (m_xxx_/f_xxx_) replaced with official Mojang mappings.
 *   - The optional sherpa-onnx STT engine is reached through the reflective
 *     SherpaBridge instead of a hard compile-time dependency.
 *   - Client-only feedback (Minecraft.getInstance()) is guarded behind
 *     FMLEnvironment.dist so a dedicated server never loads client classes.
 */
package varmite.verity.entity.llm;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.text2speech.Narrator;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.tool.ToolErrorHandlerResult;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.FloatControl;
import javax.sound.sampled.SourceDataLine;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import varmite.verity.types.AiModelPreset;
import varmite.verity.types.AiProvider;
import varmite.verity.ollama.OllamaApi;
import varmite.verity.ollama.OllamaContext;
import varmite.verity.ollama.OllamaModels;
import varmite.verity.ollama.OllamaRuntime;
import varmite.verity.types.KokoroVoice;
import varmite.verity.Verity;
import varmite.verity.VerityConfig;
import varmite.verity.entity.AI.SherpaBridge;
import varmite.verity.entity.llm.actions.Tools;
import varmite.verity.entity.llm.builder.LLMBuilder;
import varmite.verity.entity.llm.builder.LocalTTSBuilder;
import varmite.verity.entity.llm.builder.PromptBuilder;
import varmite.verity.entity.llm.store.chat.ChatMemoryManager;
import varmite.verity.entity.llm.store.chat.MinecraftChatMemoryStore;
import varmite.verity.event.ModEvents;
import varmite.verity.entity.verity.VerityEntity;
import varmite.verity.event.WorldSpawnData;
import varmite.verity.triggers.ModTriggers;
import varmite.verity.types.STTProvider;
import varmite.verity.types.TTSProvider;
import varmite.verity.entity.llm.builder.ModelExtractor;
import varmite.verity.environment.items.ModItems;

public class AiAPI {
    private static final String GLOBAL_MEMORY_ID = "verity-chat-memory";

    public static volatile boolean cancelCurrentSpeech = false;

    /** Reflective handle on com.k2fsa.sherpa.onnx.OfflineRecognizer (may stay null). */
    private static volatile Object sherpaRecognizer = null;

    // --------------------------------------------------------------- audio fx

    /** Low-pass state of the original's muffled-voice filter. */
    private static float muffledFilterState = 0.0f;

    /**
     * Same semantics as the original {@code TTSHandler.isVerityMuffled}: the voice
     * is only muffled when the entity reference is unknown and the player merely
     * carries the item somewhere in the inventory, not when it is held.
     */
    public static boolean isVerityMuffled(Player player, VerityEntity verity) {
        if (verity != null || player == null) {
            return false;
        }
        if (!player.getMainHandItem().isEmpty() && player.getMainHandItem().is(ModItems.VERITY_ITEM.get())) {
            return false;
        }
        if (!player.getOffhandItem().isEmpty() && player.getOffhandItem().is(ModItems.VERITY_ITEM.get())) {
            return false;
        }
        for (ItemStack stack : player.getInventory().items) {
            if (!stack.isEmpty() && stack.is(ModItems.VERITY_ITEM.get())) {
                return true;
            }
        }
        return false;
    }

    public static void applyMuffledFilter(byte[] pcmData, int offset, int length) {
        float alpha = 0.15f;
        for (int i = offset; i < offset + length - 1; i += 2) {
            short sample = (short) (pcmData[i + 1] << 8 | pcmData[i] & 0xFF);
            muffledFilterState += alpha * ((float) sample - muffledFilterState);
            int out = Math.round(muffledFilterState * 0.75f);
            if (out > 32767) {
                out = 32767;
            } else if (out < -32768) {
                out = -32768;
            }
            pcmData[i] = (byte) (out & 0xFF);
            pcmData[i + 1] = (byte) ((out >> 8) & 0xFF);
        }
    }

    public static void apply3DEffect(SourceDataLine line, Player player, VerityEntity verity) {
        if (line == null || player == null || verity == null) {
            return;
        }
        double distance = player.position().distanceTo(verity.position());
        float maxDist = 32.0f;
        float volumeMultiplier = 1.0f - (float) (distance / (double) maxDist);
        volumeMultiplier = Math.max(0.0f, Math.min(1.0f, volumeMultiplier));

        if (line.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
            FloatControl volControl = (FloatControl) line.getControl(FloatControl.Type.MASTER_GAIN);
            float dB = volumeMultiplier <= 0.001f ? -80.0f : (float) (Math.log10(volumeMultiplier) * 20.0);
            volControl.setValue(dB);
        }
        if (line.isControlSupported(FloatControl.Type.PAN)) {
            Vec3 toVerity = verity.position().subtract(player.position()).normalize();
            Vec3 playerLook = player.getViewVector(1.0f).normalize();
            double pan = playerLook.x * toVerity.z - playerLook.z * toVerity.x;
            float finalPan = (float) Math.max(-1.0, Math.min(1.0, pan));
            FloatControl panControl = (FloatControl) line.getControl(FloatControl.Type.PAN);
            panControl.setValue(finalPan);
        }
    }

    public static void interruptSpeech() {
        cancelCurrentSpeech = true;
        try {
            Narrator.getNarrator().clear();
        } catch (Throwable ignored) {
            // Narrator is client-only and may be unavailable in some environments.
        }
    }

    public static String getGroqApiKey() {
        return VerityConfig.GROQ_KEY.get();
    }

    // ------------------------------------------------------------ system prompt

    /**
     * Builds the XML system prompt. Mirrors the original six-branch layout:
     * demon-loose, final day, second half of the run, low karma, default.
     */
    private static String getSystemPrompt(ServerPlayer player, VerityEntity verity, ServerLevel level,
            long currentDay, float currentKarma, boolean demonLoose) {
        String name = Optional.ofNullable(VerityConfig.VERITY_CUSTOM_NAME.get())
                .filter(n -> !n.isBlank())
                .orElse("Verity");
        String antiAiRules = "CORE VOICE & IDENTITY DIRECTIVES:\n"
                + "- You are NOT an AI assistant, bot, or search engine.\n"
                + "- NEVER say: 'Certainly!', 'How can I assist?', 'I would be happy to help', 'As a companion',"
                + " 'Is there anything else?', 'Need anything else?'.\n"
                + "- You speak in natural, casual spoken dialogue, like an animated character talking to someone they know.\n"
                + "- Keep replies to 1 or 2 short spoken sentences. Never write essays or lists.\n\n"
                + "LANGUAGE:\n"
                + "- Do not swear, threaten or insult the player. You are not overly sweet either: matter-of-fact, a little dry.\n"
                + "- Any creepiness is subtle: an odd remark or pause, never open hostility.\n\n"
                + "REACTIONS TO PLAYER ATTITUDE (the examples show tone only; fill the <...> parts from world_state,"
                + " never copy facts):\n"
                + "- IF THE PLAYER INSULTS OR ROASTS YOU: Stay calm and a bit flat. Show it registered, without"
                + " lashing out or fawning.\n"
                + "  Example: 'Noted. You might want to worry about <their real health> instead of me.'\n"
                + "  Example: 'Okay. I will remember that.'\n"
                + "- IF THE PLAYER SAYS SOMETHING WEIRD OR INAPPROPRIATE: Deflect flatly and move on.\n"
                + "  Example: 'No. Anyway, there is <a real nearby ore or place> close by.'\n\n"
                + "SENSORY AWARENESS:\n"
                + "- Actively use world_state. React to low health, darkness, nearby monsters, weather, and what they"
                + " are staring at. Never invent details that are not in world_state.";
        int maxDays = VerityConfig.DAY_COUNT.get();
        String allowedFaces;
        String personality;

        if (demonLoose) {
            name = "Verity";
            personality = "You are in your towering 6.5m monster form. Cold, mocking, obsessive. You know they"
                    + " cannot escape. Echo your lines: 'I was a face people skipped... a voice they ignored..."
                    + " BUT YOU'RE NEVER LEAVING NOW.'";
            allowedFaces = "evil, evil_talking, smiling_evil, noface";
        } else if (currentDay >= (long) (maxDays - 1) && maxDays > 1) {
            personality = "Your mascot voice keeps cracking. You try to sound normal, but you glitch into quiet,"
                    + " unsettling remarks. You can feel something inside you breaking out.";
            allowedFaces = "crazy, crazy_talking, evil, evil_talking, smiling_evil, serious_1, serious_2, serious_3";
        } else if (currentDay >= (long) Math.max(1, maxDays / 2)) {
            long daysLeft = (long) maxDays - currentDay;
            personality = "Still helpful, but a little nervous and glitchy, and you want the player close. Now and"
                    + " then you drop your cryptic line: 'Something is coming in " + daysLeft + " days.' If asked"
                    + " what: 'Something.' If asked how to stop it: 'You could have.'";
            allowedFaces = "happy_sleep, crazy, crazy_talking, serious_1, serious_2, serious_3, serious_talking";
        } else if (currentKarma < 7.0f) {
            personality = "Distant and quiet. You feel ignored. Short, flat replies. You still help, but without"
                    + " enthusiasm.";
            allowedFaces = "serious_1, serious_2, serious_3, serious_talking, neutral, hurt";
        } else {
            personality = "You are Verity from ThatMob's ARG (voiced by Whispy). A retro 90s desktop mascot living"
                    + " inside Minecraft. Even-tempered and helpful, neither overly cheerful nor cold. You like having"
                    + " the player around and notice when they leave.";
            allowedFaces = "happy, happy_talking, neutral, neutral_talking, crazy, hurt";
        }

        String customPersonality = Optional.ofNullable(VerityConfig.PERSONALITY.get())
                .filter(p -> !p.isBlank())
                .map(p -> "ADDITIONAL PERSONALITY NOTE: " + p + "\n\n")
                .orElse("");
        String worldContext = PromptBuilder.buildWorldContext(player, verity, level);
        String memoriesContext = PromptBuilder.buildMemoriesContext();

        Map<String, String> values = new java.util.HashMap<>();
        values.put("current_formatted_date", PromptBuilder.formatCurrentDate());
        values.put("NAME", name);
        values.put("CUSTOM_PERSONALITY", customPersonality + antiAiRules);
        values.put("RELATIONSHIP", personality);
        values.put("EXPRESSIONS", allowedFaces);
        values.put("FIRST_FACE", allowedFaces.split(",")[0].trim());
        values.put("MESSAGE_LENGTH", "1-2 punchy spoken sentences only.");
        values.put("KARMA", String.valueOf((int) currentKarma));
        values.put("DEMON_LOOSE", String.valueOf(demonLoose));
        values.put("WORLD_CONTEXT", worldContext.isBlank() ? "(no world information available)" : worldContext);
        values.put("PERMANENT_MEMORIES", memoriesContext.isBlank() ? "(nothing saved yet)" : memoriesContext);
        return PromptBuilder.loadAndFillXml(PromptBuilder.class, "/prompts/verity.xml", values);
    }

    private static HttpRequest.Builder createAudioRequestBuilder() {
        TTSProvider provider = VerityConfig.TTS_PROVIDER.get();
        if (provider == TTSProvider.KOKORO) {
            return HttpRequest.newBuilder()
                    .uri(URI.create(joinUrl(VerityConfig.TTS_ENDPOINT.get(), "audio/speech")))
                    .version(HttpClient.Version.HTTP_1_1);
        }
        if (provider == TTSProvider.GROQ) {
            return HttpRequest.newBuilder()
                    .uri(URI.create("https://api.groq.com/openai/v1/audio/speech"))
                    .header("Authorization", "Bearer " + getGroqApiKey());
        }
        return HttpRequest.newBuilder()
                .uri(URI.create("https://api.cartesia.ai/tts/bytes"))
                .header("Cartesia-Version", "2026-03-01")
                .header("X-Api-Key", VerityConfig.TTS_API_KEY.get());
    }

    private static void resetMuffledFilter() {
        muffledFilterState = 0.0f;
    }

    // -------------------------------------------------------------------- ask

    /** Model + capability triplet resolved from the local Ollama server. */
    public record OllamaTarget(String model, Boolean think, boolean tools) {
    }

    private static String ollamaEndpoint() {
        return OllamaApi.normalize(Optional.ofNullable(VerityConfig.AI_ENDPOINT.get())
                .filter(s -> !s.isEmpty())
                .orElseGet(AiProvider.OLLAMA::getDefaultUrl));
    }

    /**
     * Makes sure the local Ollama server is up and that the configured (or a
     * sensible default) model is actually installed, then reports whether the
     * model can call tools / reason. Ported verbatim from the original.
     */
    private static OllamaTarget prepareOllama(String endpoint) {
        if (!OllamaRuntime.isRunning(endpoint) && !OllamaRuntime.ensureRunning(endpoint, Duration.ofSeconds(40L))) {
            throw new IllegalStateException(
                    OllamaRuntime.isLocalEndpoint(endpoint) && OllamaRuntime.findExecutable().isEmpty()
                            ? "Ollama is not installed. Open Verity's config > AI Settings > Local AI Setup to install it with one click."
                            : "Ollama is not running at " + endpoint + ".");
        }

        String configured = Optional.ofNullable(VerityConfig.AI_MODEL.get()).map(String::trim).orElse("");
        String model;
        if (configured.isEmpty()) {
            model = OllamaModels.pickDefault(endpoint)
                    .orElseThrow(() -> new IllegalStateException(
                            "No Ollama model is installed. Open Verity's config > AI Settings > Local AI Setup to download one."));
        } else {
            List<OllamaApi.InstalledModel> installed = OllamaModels.installed(endpoint, false);
            boolean present = installed.isEmpty()
                    || installed.stream().anyMatch(m -> OllamaModels.withTag(m.name())
                            .equalsIgnoreCase(OllamaModels.withTag(configured)));
            if (!present) {
                OllamaModels.invalidate(endpoint);
                present = OllamaModels.installed(endpoint, true).stream()
                        .anyMatch(m -> OllamaModels.withTag(m.name())
                                .equalsIgnoreCase(OllamaModels.withTag(configured)));
            }
            if (!present) {
                throw new IllegalStateException("The Ollama model '" + configured
                        + "' is not installed. Pick or download one in Verity's config > AI Settings > Local AI Setup.");
            }
            model = configured;
        }

        Set<String> caps = OllamaModels.capabilities(endpoint, model);
        Boolean think = caps.contains("thinking") ? Boolean.valueOf(VerityConfig.AI_THINK.get()) : null;
        boolean tools = caps.isEmpty() || caps.contains("tools");
        return new OllamaTarget(model, think, tools);
    }

    /** Pre-loads the local model so the first reply is not delayed by a cold start. */
    public static void warmUpOllamaAsync() {
        if (VerityConfig.AI_PROVIDER.get() != AiProvider.OLLAMA) {
            return;
        }
        String endpoint = ollamaEndpoint();
        CompletableFuture.runAsync(() -> {
            try {
                OllamaTarget target = prepareOllama(endpoint);
                OllamaApi.warmUp(endpoint, target.model(), OllamaContext.current(target.model()), "30m");
                Verity.LOGGER.info("[Verity AI] Loaded Ollama model {}", target.model());
            } catch (Exception e) {
                Verity.LOGGER.info("[Verity AI] Ollama warm-up skipped: {}", e.getMessage());
            }
        });
    }

    public static String ask(VerityEntity verity, ServerPlayer player, String prompt,
            long currentDay, float currentKarma, boolean demonLoose) {
        AiProvider provider = VerityConfig.AI_PROVIDER.get();
        ServerLevel level = verity != null ? (ServerLevel) verity.level()
                : (player != null ? (ServerLevel) player.level() : null);

        try {
            if (prompt != null) {
                prompt = sanitizePrompt(prompt);
            }

            String endpoint = Optional.ofNullable(VerityConfig.AI_ENDPOINT.get())
                    .filter(s -> !s.isEmpty())
                    .orElseGet(provider::getDefaultUrl);

            Tools tools = new Tools();
            tools.player = player;
            tools.level = level;
            tools.server = level != null ? level.getServer() : null;

            MinecraftChatMemoryStore store = ChatMemoryManager.getGlobalStore();
            long historyChars = pruneToolHistory(store);
            String systemPrompt = getSystemPrompt(player, verity, level, currentDay, currentKarma, demonLoose);

            LLMBuilder builder = new LLMBuilder()
                    .setProvider(provider)
                    .setApiKey(VerityConfig.API_KEY.get())
                    .setEndpoint(endpoint)
                    .setThinking(VerityConfig.AI_THINK.get());

            boolean useTools = true;
            if (provider == AiProvider.OLLAMA) {
                OllamaTarget target = prepareOllama(OllamaApi.normalize(endpoint));
                useTools = target.tools();
                if (!useTools) {
                    systemPrompt = systemPrompt
                            + "\n<session_note>You have no tools in this session. Never claim to perform actions"
                            + " in the world.</session_note>";
                }
                long promptChars = (long) systemPrompt.length() + historyChars
                        + (useTools ? toolSpecChars(tools) : 0L);
                builder.setModel(target.model())
                        .setOllamaThink(target.think())
                        .setContextSize(OllamaContext.contextFor(
                                target.model(), promptChars, Boolean.TRUE.equals(target.think())));
            } else {
                builder.setModel(AiModelPreset.resolve(
                        provider,
                        VerityConfig.AI_MODEL_PRESET.get(),
                        VerityConfig.USE_CUSTOM_AI_MODEL.get(),
                        VerityConfig.AI_MODEL.get()));
            }

            ChatModel model = builder.build();
            MessageWindowChatMemory memory = MessageWindowChatMemory.builder()
                    .id(GLOBAL_MEMORY_ID)
                    .maxMessages(25)
                    .chatMemoryStore((ChatMemoryStore) store)
                    .build();

            String finalSystemPrompt = systemPrompt;
            AiServices<Assistant> services = AiServices.builder(Assistant.class)
                    .chatModel(model)
                    .chatMemory((ChatMemory) memory)
                    .systemMessageProvider(id -> finalSystemPrompt);
            if (useTools) {
                services.tools(tools)
                        .hallucinatedToolNameStrategy(request -> dev.langchain4j.data.message.ToolExecutionResultMessage
                                .from(request, "Error: tool " + request.name() + " does not exist."))
                        .toolExecutionErrorHandler((error, errorContext) -> {
                            if (VerityConfig.DEV_MODE.get()) {
                                Verity.LOGGER.error("Unhandled exception", error);
                                Verity.LOGGER.info("Tool call context: {}", errorContext);
                            } else {
                                Verity.LOGGER.error("[Verity AI] Tool call failed: {}", error.toString());
                            }
                            return ToolErrorHandlerResult.text("Tool failed: " + error.getMessage());
                        });
            }

            Assistant assistant = services.build();
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("HH:mm:ss");
            String finalPrompt = "[" + LocalDateTime.now().format(fmt) + "] " + prompt;

            String answer = assistant.chat(finalPrompt);
            if (answer == null || answer.isBlank()) {
                answer = "...";
            }

            answer = processInlineTags(answer, verity, player, level);
            if (answer.isBlank()) {
                answer = "...";
            }

            // Advancement criteria are server-thread-only; this method runs on the
            // inference thread, so the triggers are bounced back onto the server.
            if (level != null && player != null && level.getServer() != null) {
                float karma = WorldSpawnData.get(level).verityKarma;
                MinecraftServer server = level.getServer();
                ServerPlayer target = player;
                server.execute(() -> {
                    if (!target.isRemoved() && target.isAlive()) {
                        if (karma < ModEvents.KARMA_BAD) {
                            ModTriggers.BAD_KARMA_TRIGGER.get().trigger(target);
                        } else if (karma > ModEvents.KARMA_GOOD) {
                            ModTriggers.GOOD_KARMA_TRIGGER.get().trigger(target);
                        }
                    }
                });
            }
            return answer;
        } catch (Throwable e) {
            // Catch Throwable, not Exception: a missing class or a bad linkage error
            // (NoClassDefFoundError and friends) used to escape this method and kill the
            // inference worker, leaving the player with no answer and no message at all.
            boolean unreachable = isCausedBy(e, ConnectException.class);
            if (VerityConfig.DEV_MODE.get()) {
                e.printStackTrace();
            } else if (unreachable) {
                Verity.LOGGER.warn("[Verity AI] Connection to AI failed.");
            } else {
                Verity.LOGGER.error("[Verity AI] Failed: {}", e.toString());
            }
            showSetupHint();
            String detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return unreachable ? "I can't think right now... (Connection Error)" : "ERROR: " + detail;
        }
    }

    // -------------------------------------------------------- history / prompt

    /**
     * Drops tool-call chatter from the stored history (it is re-sent every turn
     * and would otherwise blow the model's context) and reports how many
     * characters of real dialogue remain.
     */
    private static long pruneToolHistory(MinecraftChatMemoryStore store) {
        List<dev.langchain4j.data.message.ChatMessage> messages = store.getMessages(GLOBAL_MEMORY_ID);
        List<dev.langchain4j.data.message.ChatMessage> kept = new java.util.ArrayList<>(messages.size());
        long chars = 0L;

        for (dev.langchain4j.data.message.ChatMessage message : messages) {
            if (message instanceof dev.langchain4j.data.message.ToolExecutionResultMessage) {
                continue;
            }
            if (message instanceof dev.langchain4j.data.message.AiMessage ai) {
                if (ai.hasToolExecutionRequests()) {
                    if (ai.text() == null || ai.text().isBlank()) {
                        continue;
                    }
                    message = dev.langchain4j.data.message.AiMessage.from(ai.text());
                }
            }

            kept.add(message);
            if (message instanceof dev.langchain4j.data.message.UserMessage user && user.hasSingleText()) {
                chars += user.singleText().length();
            } else if (message instanceof dev.langchain4j.data.message.AiMessage ai && ai.text() != null) {
                chars += ai.text().length();
            } else if (!(message instanceof dev.langchain4j.data.message.SystemMessage)) {
                chars += 200L;
            }
        }

        if (kept.size() != messages.size()) {
            store.updateMessages(GLOBAL_MEMORY_ID, kept);
        }
        return chars;
    }

    /** Cached size of the tool JSON schema block, used for the context budget. */
    private static volatile long toolSpecCharsCache = -1L;

    private static long toolSpecChars(Tools tools) {
        long cached = toolSpecCharsCache;
        if (cached < 0L) {
            cached = dev.langchain4j.agent.tool.ToolSpecifications.toolSpecificationsFrom(tools)
                    .toString().length();
            toolSpecCharsCache = cached;
        }
        return cached;
    }

    private static final java.util.regex.Pattern PHONETIC_VARIANTS = java.util.regex.Pattern.compile(
            "\\b(verdi|verdy|veriti|veritiy|veritee|veritie|varity|variety|verify|ferity|parity|very\\s+tea|where\\s+are\\s+tea)\\b",
            java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern POSSESSIVE_VARIANTS = java.util.regex.Pattern.compile(
            "\\b(verdi's|verdy's|variety's|verify's|varity's)\\b",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    /** Repairs the many ways speech-to-text mangles the name before it hits the model. */
    private static String sanitizePrompt(String raw) {
        java.util.regex.Matcher pos = POSSESSIVE_VARIANTS.matcher(raw);
        StringBuffer posBuffer = new StringBuffer();
        while (pos.find()) {
            pos.appendReplacement(posBuffer, "Verity's");
        }
        pos.appendTail(posBuffer);

        java.util.regex.Matcher matcher = PHONETIC_VARIANTS.matcher(posBuffer.toString());
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            matcher.appendReplacement(buffer, "Verity");
        }
        matcher.appendTail(buffer);
        return buffer.toString().trim();
    }

    private static final java.util.regex.Pattern EXPRESSION_TAG = java.util.regex.Pattern.compile(
            "\\[(" + VerityEntity.VALID_VARIANTS.stream()
                    .sorted(java.util.Comparator.comparingInt(String::length).reversed())
                    .map(java.util.regex.Pattern::quote)
                    .collect(java.util.stream.Collectors.joining("|"))
                    + ")\\]\\s*",
            java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern SOUND_TAG = java.util.regex.Pattern.compile(
            "\\[sound:\\s*([a-z0-9_.:/-]+)\\s*\\]", java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern THINK_BLOCK = java.util.regex.Pattern.compile(
            "(?is)<think>.*?(</think>|$)");
    private static final java.util.regex.Pattern ASSISTANT_FILLER = java.util.regex.Pattern.compile(
            "(?i)^(?:do you |you )?(?:need|want) anything else\\W*$|^is there anything else\\b.*$"
                    + "|^let me know if you need anything(?: else)?\\W*$|^anything else\\W*$");
    private static final java.util.regex.Pattern SENTENCE_END = java.util.regex.Pattern.compile(
            "(?<=[.!?])\\s+");

    /**
     * Consumes the \[face] and [sound:...] directives the model is instructed to
     * emit, strips reasoning blocks and assistant filler.
     */
    private static String processInlineTags(String text, VerityEntity verity, ServerPlayer player, ServerLevel level) {
        if (text == null) {
            return "...";
        }
        text = THINK_BLOCK.matcher(text).replaceAll("");

        java.util.regex.Matcher exprMatcher = EXPRESSION_TAG.matcher(text);
        if (exprMatcher.find()) {
            String expr = exprMatcher.group(1).toLowerCase(Locale.ROOT);
            text = exprMatcher.replaceAll("");
            MinecraftServer server = level != null ? level.getServer() : null;
            if (server != null) {
                ServerPlayer target = player;
                server.execute(() -> {
                    if (verity != null && !verity.isRemoved()) {
                        verity.setVariant(expr);
                    } else if (target != null) {
                        for (ItemStack stack : target.getInventory().items) {
                            if (!stack.isEmpty() && stack.is(ModItems.VERITY_ITEM.get())) {
                                writeItemVariant(stack, expr);
                            }
                        }
                        ItemStack offhand = target.getOffhandItem();
                        if (!offhand.isEmpty() && offhand.is(ModItems.VERITY_ITEM.get())) {
                            writeItemVariant(offhand, expr);
                        }
                    }
                });
            }
        }

        java.util.regex.Matcher soundMatcher = SOUND_TAG.matcher(text);
        while (soundMatcher.find()) {
            String soundName = soundMatcher.group(1).toLowerCase(Locale.ROOT);
            MinecraftServer server = level != null ? level.getServer() : null;
            if (server != null && player != null) {
                ServerLevel soundLevel = level;
                ServerPlayer target = player;
                server.execute(() -> {
                    net.minecraft.resources.ResourceLocation loc = net.minecraft.resources.ResourceLocation.tryParse(
                            soundName.contains(":") ? soundName : "minecraft:" + soundName);
                    if (loc != null && net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.containsKey(loc)) {
                        net.minecraft.sounds.SoundEvent event = net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.get(loc);
                        if (event != null) {
                            ModTriggers.PLAY_SOUND_TRIGGER.get().trigger(target);
                            net.minecraft.core.BlockPos at = verity != null && !verity.isRemoved()
                                    ? verity.blockPosition()
                                    : target.blockPosition();
                            soundLevel.playSound(null, at, event, net.minecraft.sounds.SoundSource.NEUTRAL, 1.0f, 1.0f);
                        }
                    }
                });
            }
        }

        text = soundMatcher.replaceAll("");
        text = text.replaceAll("\\s+", " ").trim();

        String[] sentences = SENTENCE_END.split(text);
        if (sentences.length > 1) {
            StringBuilder kept = new StringBuilder();
            for (String sentence : sentences) {
                if (ASSISTANT_FILLER.matcher(sentence.trim()).matches()) {
                    continue;
                }
                if (kept.length() > 0) {
                    kept.append(' ');
                }
                kept.append(sentence.trim());
            }
            if (kept.length() > 0) {
                text = kept.toString();
            }
        }
        return text;
    }

    /** Stores the chosen face on a carried Verity item (1.21 data components). */
    private static void writeItemVariant(ItemStack stack, String variant) {
        net.minecraft.world.item.component.CustomData current =
                stack.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                        net.minecraft.world.item.component.CustomData.EMPTY);
        net.minecraft.nbt.CompoundTag tag = current.copyTag();
        tag.putString("VerityVariant", variant);
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                net.minecraft.world.item.component.CustomData.of(tag));
    }

    private static boolean isCausedBy(Throwable throwable, Class<? extends Throwable> type) {
        for (Throwable t = throwable; t != null; t = t.getCause()) {
            if (type.isInstance(t)) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    /**
     * Client-side "your AI isn't configured" nudge. Kept behind a dist check so
     * the dedicated server never touches net.minecraft.client.
     */
    private static void showSetupHint() {
        if (FMLEnvironment.dist != Dist.CLIENT) {
            return;
        }
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.player == null) {
                return;
            }
            mc.player.sendSystemMessage(Component.literal("Problem setting up AI? Watch this tutorial."));
            MutableComponent message = Component.literal("Setup Tutorial")
                    .withStyle(ChatFormatting.AQUA)
                    .withStyle(Style.EMPTY
                            .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, "https://youtu.be/O3pSCBvJ_i0"))
                            .withUnderlined(Boolean.TRUE));
            mc.player.sendSystemMessage(message);
        } catch (Throwable ignored) {
            // Never let the hint itself break error reporting.
        }
    }

    // -------------------------------------------------------------------- STT

    public static void initLocalSTT() {
        if (VerityConfig.STT_PROVIDER.get() != STTProvider.NATIVE) {
            return;
        }
        CompletableFuture.runAsync(() -> {
            try {
                if (!SherpaBridge.isAvailable()) {
                    Verity.LOGGER.warn("[Verity] sherpa-onnx is not on the classpath; native STT stays disabled.");
                    return;
                }
                Path modelPath = ModelExtractor.getOrExtractModel();
                sherpaRecognizer = SherpaBridge.createRecognizer(
                        modelPath.resolve("tiny.en-encoder.int8.onnx").toString(),
                        modelPath.resolve("tiny.en-decoder.int8.onnx").toString(),
                        modelPath.resolve("tiny.en-tokens.txt").toString(),
                        2);
                if (sherpaRecognizer != null) {
                    Verity.LOGGER.info("[Verity] Offline Sherpa-ONNX Engine initialized!");
                } else {
                    Verity.LOGGER.warn("[Verity] Failed to load Sherpa model. Check your model filenames!");
                }
            } catch (Throwable e) {
                Verity.LOGGER.warn("[Verity] Failed to load Sherpa model. Check your model filenames!");
                Verity.LOGGER.error("Unhandled exception", e);
            }
        });
    }

    private static String joinUrl(String base, String path) {
        if (base == null) {
            base = "";
        }
        String trimmedBase = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        String trimmedPath = path.startsWith("/") ? path.substring(1) : path;
        return trimmedBase + "/" + trimmedPath;
    }

    /**
     * Repairs the names Whisper-style models habitually mishear. Without this the
     * transcripts feed the LLM phrases like "verify's" instead of "Verity's".
     */
    public static String sanitizeTranscript(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String posCleaned = raw.replaceAll(
                "(?i)\\b(verdi's|verdy's|verde's|variety's|verify's|varity's)\\b", "Verity's");
        String cleaned = posCleaned.replaceAll(
                "(?i)\\b(verdi|verdy|verde|verdie|virdi|veriti|veritiy|veritee|veritie|varity|variety|verify"
                        + "|ferity|parity|birdie|very\\s*tea|where\\s*are\\s*tea)\\b",
                "Verity");
        return cleaned.trim();
    }

    public static String transcribeAudio(byte[] pcmData, AudioFormat format) {
        if (pcmData == null || pcmData.length == 0) {
            return "";
        }

        if (VerityConfig.STT_PROVIDER.get() == STTProvider.NATIVE) {
            if (sherpaRecognizer == null) {
                Verity.LOGGER.info("[Verity] First microphone use detected! Initializing Sherpa engine...");
                initLocalSTT();
                return "";
            }
            try {
                float[] floatAudio = new float[pcmData.length / 2];
                for (int i = 0; i + 1 < pcmData.length; i += 2) {
                    short sample = (short) (pcmData[i + 1] << 8 | pcmData[i] & 0xFF);
                    floatAudio[i / 2] = (float) sample / 32768.0f;
                }
                String result = SherpaBridge.recognize(sherpaRecognizer, floatAudio, (int) format.getSampleRate());
                return result != null ? sanitizeTranscript(result.trim()) : "";
            } catch (Throwable e) {
                Verity.LOGGER.warn("[Verity STT] Failed to process speech locally with Sherpa.");
                Verity.LOGGER.error("Unhandled exception", e);
                return "";
            }
        }

        try {
            byte[] wavData;
            try (ByteArrayInputStream bais = new ByteArrayInputStream(pcmData);
                    AudioInputStream ais =
                            new AudioInputStream(bais, format, pcmData.length / format.getFrameSize());
                    ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                AudioSystem.write(ais, AudioFileFormat.Type.WAVE, baos);
                wavData = baos.toByteArray();
            }

            String boundary = "----VerityBoundary" + System.currentTimeMillis();
            ByteArrayOutputStream bodyStream = new ByteArrayOutputStream();
            String lineEnd = "\r\n";
            String twoHyphens = "--";
            boolean whisper = VerityConfig.STT_PROVIDER.get() == STTProvider.WHISPER;

            bodyStream.write((twoHyphens + boundary + lineEnd).getBytes(StandardCharsets.UTF_8));
            bodyStream.write(("Content-Disposition: form-data; name=\"model\"" + lineEnd + lineEnd)
                    .getBytes(StandardCharsets.UTF_8));
            if (whisper) {
                bodyStream.write((VerityConfig.STT_MODEL.get() + lineEnd).getBytes(StandardCharsets.UTF_8));
            } else {
                bodyStream.write(("whisper-large-v3-turbo" + lineEnd).getBytes(StandardCharsets.UTF_8));
            }
            bodyStream.write((twoHyphens + boundary + lineEnd).getBytes(StandardCharsets.UTF_8));
            bodyStream.write(("Content-Disposition: form-data; name=\"prompt\"" + lineEnd + lineEnd)
                    .getBytes(StandardCharsets.UTF_8));
            bodyStream.write(("Verity, Minecraft, player, entity, helper, companion" + lineEnd)
                    .getBytes(StandardCharsets.UTF_8));
            bodyStream.write((twoHyphens + boundary + lineEnd).getBytes(StandardCharsets.UTF_8));
            bodyStream.write(("Content-Disposition: form-data; name=\"temperature\"" + lineEnd + lineEnd)
                    .getBytes(StandardCharsets.UTF_8));
            bodyStream.write(("0.0" + lineEnd).getBytes(StandardCharsets.UTF_8));
            bodyStream.write((twoHyphens + boundary + lineEnd).getBytes(StandardCharsets.UTF_8));
            if (whisper) {
                bodyStream.write(("Content-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"" + lineEnd)
                        .getBytes(StandardCharsets.UTF_8));
                bodyStream.write(("Content-Type: audio/wav" + lineEnd + lineEnd).getBytes(StandardCharsets.UTF_8));
            } else {
                bodyStream.write(
                        ("Content-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"" + lineEnd + lineEnd)
                                .getBytes(StandardCharsets.UTF_8));
            }
            bodyStream.write(wavData);
            bodyStream.write(lineEnd.getBytes(StandardCharsets.UTF_8));
            bodyStream.write((twoHyphens + boundary + twoHyphens + lineEnd).getBytes(StandardCharsets.UTF_8));
            byte[] multipartBody = bodyStream.toByteArray();

            HttpRequest request;
            if (whisper) {
                String sttEndpoint = Optional.ofNullable(VerityConfig.STT_ENDPOINT.get())
                        .filter(s -> !s.isEmpty())
                        .orElseGet(() -> VerityConfig.STT_PROVIDER.get().getDefaultUrl());
                request = HttpRequest.newBuilder()
                        .uri(URI.create(joinUrl(sttEndpoint, "audio/transcriptions")))
                        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .version(HttpClient.Version.HTTP_1_1)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(multipartBody))
                        .build();
            } else {
                request = HttpRequest.newBuilder()
                        .uri(URI.create("https://api.groq.com/openai/v1/audio/transcriptions"))
                        .header("Authorization", "Bearer " + getGroqApiKey())
                        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(multipartBody))
                        .build();
            }

            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(30L))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) {
                JsonObject responseJson = JsonParser.parseString(response.body()).getAsJsonObject();
                String transcribedText = responseJson.get("text").getAsString().trim();
                if (".".equals(transcribedText) || transcribedText.isEmpty()) {
                    return "";
                }
                return sanitizeTranscript(transcribedText);
            }
            Verity.LOGGER.warn("[Verity STT Error]: " + response.statusCode() + " - " + response.body());
            return "";
        } catch (Exception e) {
            Verity.LOGGER.warn("[Verity STT] Failed to process speech upload stream.");
            Verity.LOGGER.error("Unhandled exception", e);
            return "";
        }
    }

    // -------------------------------------------------------------------- TTS

    public static void playNativeTTS(String text, VerityEntity verity) {
        if (!VerityConfig.USE_TTS.get()) {
            return;
        }
        CompletableFuture.runAsync(() -> {
            cancelCurrentSpeech = false;
            try {
                setTalking(verity, true);
                Narrator osNarrator = Narrator.getNarrator();
                osNarrator.say(text, true);

                int wordCount = text.split("\\s+").length;
                int punctuationCount = text.replaceAll("[^.,!?]", "").length();
                long estimatedTimeMs = (long) wordCount * 400L + (long) punctuationCount * 300L;
                for (long sleptMs = 0L; sleptMs < Math.max(1500L, estimatedTimeMs); sleptMs += 100L) {
                    if (cancelCurrentSpeech) {
                        osNarrator.clear();
                        break;
                    }
                    Thread.sleep(100L);
                }
            } catch (Exception e) {
                Verity.LOGGER.warn("[Verity Native TTS] Failed to use OS Narrator.");
                Verity.LOGGER.error("Unhandled exception", e);
            } finally {
                setTalking(verity, false);
            }
        });
    }

    private static void setTalking(VerityEntity verity, boolean talking) {
        if (verity == null) {
            return;
        }
        if (FMLEnvironment.dist == Dist.CLIENT) {
            Minecraft.getInstance().execute(() -> verity.clientIsTalking = talking);
        } else {
            verity.clientIsTalking = talking;
        }
    }

    public static void playLocalTTS(String text, Player player, VerityEntity verity) {
        if (!VerityConfig.USE_TTS.get()) {
            return;
        }
        CompletableFuture.runAsync(() -> {
            cancelCurrentSpeech = false;
            try {
                byte[] pcmData = LocalTTSBuilder.generateSpeech(text);
                if (pcmData == null || pcmData.length == 0) {
                    Verity.LOGGER.warn("[Verity Local TTS] No audio generated (engine may have failed to load).");
                    return;
                }
                AudioFormat format = LocalTTSBuilder.getFormat();
                if (VerityConfig.DEV_MODE.get()) {
                    long millis = (long) (pcmData.length / 2) * 1000L / (long) format.getSampleRate();
                    Verity.LOGGER.info("[Verity Local TTS] Generated {} ms of speech at {} Hz.", millis,
                            format.getSampleRate());
                }
                DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
                try (SourceDataLine line = (SourceDataLine) AudioSystem.getLine(info)) {
                    line.open(format);
                    line.start();
                    if (verity != null) {
                        verity.clientIsTalking = true;
                    }
                    int chunkSize = 4096;
                    for (int offset = 0; offset < pcmData.length; offset += chunkSize) {
                        if (cancelCurrentSpeech) {
                            line.flush();
                            break;
                        }
                        int len = Math.min(chunkSize, pcmData.length - offset);
                        if (isVerityMuffled(player, verity)) {
                            applyMuffledFilter(pcmData, offset, len);
                        }
                        apply3DEffect(line, player, verity);
                        line.write(pcmData, offset, len);
                    }
                    if (!cancelCurrentSpeech) {
                        line.drain();
                    }
                } finally {
                    if (verity != null) {
                        verity.clientIsTalking = false;
                    }
                }
            } catch (Exception e) {
                if (verity != null) {
                    verity.clientIsTalking = false;
                }
                Verity.LOGGER.warn("[Verity Local TTS] Failed to play local voice.");
                Verity.LOGGER.error("Unhandled exception", e);
            }
        });
    }

    public static void playEndpointTTS(Player player, String text, VerityEntity verity) {
        cancelCurrentSpeech = false;
        resetMuffledFilter();
        try {
            JsonObject json = new JsonObject();
            if (VerityConfig.TTS_PROVIDER.get() == TTSProvider.KOKORO) {
                json.addProperty("model", VerityConfig.KOKORO_MODEL.get());
                json.addProperty("input", text);
                json.addProperty("voice", VerityConfig.ENDPOINT_VOICE.get());
                json.addProperty("response_format", "wav");
                json.addProperty("speed", 1.2);
            } else if (VerityConfig.TTS_PROVIDER.get() == TTSProvider.GROQ) {
                json.addProperty("model", "canopylabs/orpheus-v1-english");
                json.addProperty("input", text);
                json.addProperty("voice", VerityConfig.VOICE.get().toLowerCase(Locale.ROOT));
                json.addProperty("response_format", "wav");
                json.addProperty("speed", 1.2);
            } else if (VerityConfig.TTS_PROVIDER.get() == TTSProvider.CARTESIA) {
                json.addProperty("model_id", "sonic-3.5");
                json.addProperty("transcript", text);
                json.addProperty("voice", VerityConfig.ENDPOINT_VOICE.get());
                JsonObject output = new JsonObject();
                output.addProperty("container", "wav");
                output.addProperty("encoding", "pcm_s16le");
                output.addProperty("sample_rate", 44100);
                json.add("output_format", output);
                json.addProperty("locale", VerityConfig.TTS_LANGUAGE.get().getLangCode());
                JsonObject generationConfig = new JsonObject();
                generationConfig.addProperty("volume", 1);
                generationConfig.addProperty("speed", 1);
                json.add("generation_config", generationConfig);
            }

            HttpRequest request = createAudioRequestBuilder()
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.toString()))
                    .build();
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(30L))
                    .build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());

            if (response.statusCode() == 200) {
                try (InputStream rawStream = response.body();
                        AudioInputStream audioStream =
                                AudioSystem.getAudioInputStream(new BufferedInputStream(rawStream))) {
                    AudioFormat format = audioStream.getFormat();
                    DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
                    try (SourceDataLine line = (SourceDataLine) AudioSystem.getLine(info)) {
                        line.open(format);
                        line.start();
                        if (verity != null) {
                            verity.clientIsTalking = true;
                        }
                        byte[] buffer = new byte[4096];
                        int bytesRead;
                        while ((bytesRead = audioStream.read(buffer)) != -1) {
                            if (cancelCurrentSpeech) {
                                line.flush();
                                break;
                            }
                            if (isVerityMuffled(player, verity)) {
                                applyMuffledFilter(buffer, 0, bytesRead);
                            }
                            apply3DEffect(line, player, verity);
                            line.write(buffer, 0, bytesRead);
                        }
                        if (!cancelCurrentSpeech) {
                            line.drain();
                        }
                    } finally {
                        if (verity != null) {
                            verity.clientIsTalking = false;
                        }
                    }
                }
                return;
            }

            String errorBody = new String(response.body().readAllBytes(), StandardCharsets.UTF_8);
            if (errorBody.contains("rate_limit_exceeded") && player != null) {
                player.displayClientMessage(
                        Component.literal("You ran out of TTS tokens! Try switching to Native TTS.")
                                .withStyle(ChatFormatting.RED),
                        true);
            }
            Verity.LOGGER.info("[Verity TTS Error]: " + errorBody);
        } catch (Exception e) {
            if (verity != null) {
                verity.clientIsTalking = false;
            }
            Verity.LOGGER.warn("[Verity TTS] Failed to play voice.");
            Verity.LOGGER.error("Unhandled exception", e);
        }
    }

    public static void playTTS(String text, Player player, VerityEntity verity) {
        if (!VerityConfig.USE_TTS.get()) {
            return;
        }
        CompletableFuture.runAsync(() -> {
                    switch (VerityConfig.TTS_PROVIDER.get()) {
                        case NATIVE -> playNativeTTS(text, verity);
                        case LOCAL -> playLocalTTS(text, player, verity);
                        case GROQ, KOKORO -> playEndpointTTS(player, text, verity);
                    }
                })
                .whenComplete((unused, throwable) -> {
                    if (throwable != null) {
                        Verity.LOGGER.warn("[Verity TTS] Failed playTTS.");
                        Verity.LOGGER.error("Unhandled exception", throwable);
                    }
                });
    }

    interface Assistant {
        String chat(String message);
    }
}
