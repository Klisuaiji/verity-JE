package varmite.verity.types;

import java.util.Map;

/**
 * Locale sent to cloud TTS providers (Cartesia and any OpenAI-compatible endpoint).
 *
 * <p>The offline Piper voice ignores this value: it downloads one English model on first
 * use, so this only chooses the locale for the cloud providers.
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
