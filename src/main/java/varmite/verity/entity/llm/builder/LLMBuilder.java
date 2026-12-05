/*
 * Ported from Verity 6.1 (Forge 1.20.1) to NeoForge 1.21.1.
 * Builds a langchain4j ChatModel for the configured provider.
 */
package varmite.verity.entity.llm.builder;

import java.time.Duration;
import java.util.Map;

import dev.langchain4j.http.client.HttpClientBuilder;
import dev.langchain4j.http.client.jdk.JdkHttpClientBuilder;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.googleai.GeminiThinkingConfig;
import dev.langchain4j.model.googleai.GoogleAiGeminiChatModel;
import dev.langchain4j.model.mistralai.MistralAiChatModel;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.model.ollama.OllamaChatRequestParameters;
import dev.langchain4j.model.openai.OpenAiChatModel;
import varmite.verity.VerityConfig;
import varmite.verity.types.AiProvider;

public class LLMBuilder {
    /**
     * langchain4j resolves its HTTP client through {@code ServiceLoader}, and a nested
     * JarJar library's {@code META-INF/services} entry is invisible to that lookup at
     * runtime ("No HTTP client has been found in the classpath"). Every model is given
     * an explicit JDK client so AI works in the packaged jar and in dev runs alike.
     */
    private static final HttpClientBuilder HTTP_CLIENT =
            new JdkHttpClientBuilder().connectTimeout(Duration.ofSeconds(15));
    private AiProvider provider;
    private String model;
    private String endpoint;
    private String apiKey;
    private boolean thinking = false;
    private Boolean ollamaThink;
    private int contextSize = 8192;

    public LLMBuilder setProvider(AiProvider provider) {
        this.provider = provider;
        return this;
    }

    public LLMBuilder setModel(String model) {
        this.model = model;
        return this;
    }

    public LLMBuilder setEndpoint(String endpoint) {
        // Java's HttpClient resolves "localhost" via IPv6 first on Windows, which
        // Ollama does not bind by default — force the IPv4 loopback.
        this.endpoint = endpoint == null ? null : endpoint.replace("localhost", "127.0.0.1");
        return this;
    }

    public LLMBuilder setApiKey(String apiKey) {
        this.apiKey = apiKey;
        return this;
    }

    public LLMBuilder setThinking(boolean thinking) {
        this.thinking = thinking;
        return this;
    }

    /** Tri-state reasoning switch for Ollama (null = let the model decide). */
    public LLMBuilder setOllamaThink(Boolean think) {
        this.ollamaThink = think;
        return this;
    }

    public LLMBuilder setContextSize(int contextSize) {
        this.contextSize = contextSize;
        return this;
    }

    public ChatModel build() {
        return switch (this.provider) {
            case OLLAMA -> OllamaChatModel.builder()
                    .baseUrl(this.endpoint)
                    .modelName(this.model)
                    .numCtx(this.contextSize)
                    .numPredict(Boolean.TRUE.equals(this.ollamaThink) ? 3072 : 1024)
                    .think(this.ollamaThink)
                    .timeout(Duration.ofMinutes(5L))
                    .maxRetries(0)
                    .httpClientBuilder(HTTP_CLIENT)
                    .defaultRequestParameters(OllamaChatRequestParameters.builder().keepAlive(1800).build())
                    .logResponses(VerityConfig.DEV_MODE.get())
                    .build();
            case OPENAI -> {
                OpenAiChatModel.OpenAiChatModelBuilder builder = OpenAiChatModel.builder()
                        .baseUrl(this.endpoint)
                        .apiKey(this.apiKey)
                        .modelName(this.model)
                        .returnThinking(this.thinking)
                        .httpClientBuilder(HTTP_CLIENT)
                        .logResponses(VerityConfig.DEV_MODE.get());
                if (isOpenAiReasoningModel()) {
                    builder.reasoningEffort(this.thinking ? "medium" : "none");
                } else {
                    builder.temperature(0.8);
                }
                yield builder.build();
            }
            case GEMINI -> {
                GoogleAiGeminiChatModel.GoogleAiGeminiChatModelBuilder builder = GoogleAiGeminiChatModel.builder()
                        .apiKey(this.apiKey)
                        .modelName(this.model)
                        .temperature(0.8)
                        .httpClientBuilder(HTTP_CLIENT)
                        .logResponses(VerityConfig.DEV_MODE.get());
                if (this.model.startsWith("gemini-3.5-")) {
                    // Same intent as the original's thinkingBudget(-1 / 0): -1 leaves
                    // the model in dynamic-thinking mode, 0 disables it.
                    builder.thinkingConfig(GeminiThinkingConfig.builder()
                            .thinkingBudget(Integer.valueOf(this.thinking ? -1 : 0))
                            .build());
                }
                yield builder.build();
            }
            case GROQ -> {
                OpenAiChatModel.OpenAiChatModelBuilder builder = OpenAiChatModel.builder()
                        .baseUrl("https://api.groq.com/openai/v1/")
                        .apiKey(this.apiKey)
                        .modelName(this.model)
                        .returnThinking(this.thinking)
                        .temperature(0.8)
                        .httpClientBuilder(HTTP_CLIENT)
                        .logResponses(VerityConfig.DEV_MODE.get());
                if (isGptOssModel()) {
                    builder.reasoningEffort(this.thinking ? "medium" : "low")
                            .customParameters(Map.of("reasoning_format", "hidden"));
                }
                yield builder.build();
            }
            case OPENROUTER -> {
                OpenAiChatModel.OpenAiChatModelBuilder builder = OpenAiChatModel.builder()
                        .baseUrl("https://openrouter.ai/api/v1/")
                        .apiKey(this.apiKey)
                        .modelName(this.model)
                        .returnThinking(this.thinking)
                        .temperature(0.8)
                        .httpClientBuilder(HTTP_CLIENT)
                        .logResponses(VerityConfig.DEV_MODE.get());
                if (isGptOssModel()) {
                    builder.customParameters(Map.of("reasoning",
                            Map.of("effort", this.thinking ? "medium" : "low", "exclude", true)));
                }
                yield builder.build();
            }
            case MISTRAL -> MistralAiChatModel.builder()
                    .apiKey(this.apiKey)
                    .modelName(this.model)
                    .temperature(0.8)
                    .httpClientBuilder(HTTP_CLIENT)
                    .logResponses(VerityConfig.DEV_MODE.get())
                    .build();
        };
    }

    private boolean isOpenAiReasoningModel() {
        return this.model.startsWith("gpt-5")
                || this.model.startsWith("o1")
                || this.model.startsWith("o3")
                || this.model.startsWith("o4");
    }

    private boolean isGptOssModel() {
        return this.model.startsWith("openai/gpt-oss-");
    }
}
