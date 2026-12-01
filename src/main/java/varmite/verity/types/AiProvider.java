package varmite.verity.types;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Supported chat-completion backends.
 *
 * <p>The URLs are the OpenAI-compatible <em>base</em> URLs that langchain4j appends
 * {@code /chat/completions} to, so they must include the provider's API version path
 * ({@code /v1}, {@code /openai/v1}, {@code /api/v1}). Passing only the host produced
 * 404s on every request.
 */
public enum AiProvider {
    GEMINI,
    GROQ,
    OPENROUTER,
    MISTRAL,
    OLLAMA,
    OPENAI;

    private static final Map<AiProvider, String> DEFAULT_URLS = Map.ofEntries(
            Map.entry(GEMINI, "https://generativelanguage.googleapis.com"),
            Map.entry(GROQ, "https://api.groq.com/openai/v1"),
            Map.entry(OPENROUTER, "https://openrouter.ai/api/v1"),
            Map.entry(MISTRAL, "https://api.mistral.ai/v1"),
            Map.entry(OLLAMA, "http://127.0.0.1:11434"),
            Map.entry(OPENAI, "https://api.openai.com/v1"));

    /** @return the provider base URL, or {@code null} when the provider needs no endpoint. */
    public String getDefaultUrl() {
        return DEFAULT_URLS.get(this);
    }

    /** Ollama has no fixed model: the user has to supply a downloaded model tag. */
    public boolean requiresCustomModel() {
        return this == OLLAMA;
    }

    /** Providers without a sensible default (currently none) have to be configured by hand. */
    public static List<AiProvider> requiresEndpoint() {
        return Arrays.stream(AiProvider.values())
                .filter(provider -> provider.getDefaultUrl() == null)
                .toList();
    }
}
