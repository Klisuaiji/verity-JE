package varmite.verity.types;

import java.util.Map;

public enum TTSLanguage {
    English,
    German,
    /**
     * Cartesia's {@code zh} locale. The bundled local Piper voices pick their language
     * from the reply text itself, so this value only affects cloud providers.
     */
    Chinese;

    private static final Map<TTSLanguage, String> LANG_CODES;

    public String getLangCode() {
        return LANG_CODES.get((Object)this);
    }

    static {
        LANG_CODES = Map.ofEntries(Map.entry(English, "en"), Map.entry(German, "de"), Map.entry(Chinese, "zh"));
    }
}
