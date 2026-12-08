package varmite.verity.types;

import java.util.Map;

/**
 * Locale sent to cloud TTS providers (Cartesia and any OpenAI-compatible endpoint).
 *
 * <p>The bundled local Piper voices ignore this value: they pick the voice from the text
 * itself, so a Chinese or English reply is spoken correctly whatever is selected here.
 */
public enum TTSLanguage {
    English,
    /**
     * Cartesia's {@code zh} locale.
     */
    Chinese;

    private static final Map<TTSLanguage, String> LANG_CODES;

    public String getLangCode() {
        return LANG_CODES.get((Object)this);
    }

    static {
        LANG_CODES = Map.ofEntries(Map.entry(English, "en"), Map.entry(Chinese, "zh"));
    }
}
