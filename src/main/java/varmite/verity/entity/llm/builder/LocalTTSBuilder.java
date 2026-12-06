/*
 * Ported from Verity 6.1 (Forge 1.20.1) to NeoForge 1.21.1.
 *
 * Offline TTS (Piper / VITS through Sherpa-ONNX). 6.1 links against
 * com.k2fsa.sherpa.onnx directly; this port keeps the existing reflective
 * SherpaBridge so the mod still compiles and runs when the optional
 * sherpa-onnx jar is absent — voice then degrades to silence instead of
 * crashing the game.
 *
 * Upstream only ships the English "ryan" voice, so Chinese replies (the system
 * prompt already tells the model to answer in the player's language) were read
 * by an English phonemizer and came out as noise. Two Piper voices are bundled
 * now — en_US-ryan-medium (piper.zip) and zh_CN-huayan-medium (piper-zh.zip) —
 * sharing one espeak-ng data directory (it already carries the Mandarin and
 * Cantonese dictionaries). Each run of text is routed to the voice that can
 * pronounce it, and the resulting PCM is stitched back together.
 */
package varmite.verity.entity.llm.builder;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.sound.sampled.AudioFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import varmite.verity.entity.AI.SherpaBridge;

public class LocalTTSBuilder {
    private static final Logger LOGGER = LoggerFactory.getLogger(LocalTTSBuilder.class);
    private static final float FALLBACK_SAMPLE_RATE = 22050.0f;
    private static final float SEGMENT_GAP_SECONDS = 0.08f;

    private static Object englishEngine;
    private static Object chineseEngine;
    private static float englishRate = FALLBACK_SAMPLE_RATE;
    private static float chineseRate = FALLBACK_SAMPLE_RATE;
    private static volatile float lastRate = FALLBACK_SAMPLE_RATE;
    private static volatile boolean initialised;

    public static synchronized void init() {
        if (initialised) {
            return;
        }
        initialised = true;
        try {
            Path tempDir = Files.createTempDirectory("verity_tts_engine", new FileAttribute[0]);
            if (!extract("assets/verity/tts/piper.zip", tempDir)) {
                LOGGER.error("[Verity Local TTS] Could not find piper.zip in resources!");
                return;
            }
            englishEngine = SherpaBridge.createTts(
                    tempDir.resolve("en_US-ryan-medium.onnx").toAbsolutePath().toString(),
                    tempDir.resolve("tokens.txt").toAbsolutePath().toString(),
                    tempDir.resolve("espeak-ng-data").toAbsolutePath().toString(),
                    2);
            if (englishEngine != null) {
                englishRate = SherpaBridge.getSampleRate(englishEngine, FALLBACK_SAMPLE_RATE);
                LOGGER.info("[Verity Local TTS] Piper Engine Initialized Successfully.");
            } else {
                LOGGER.error("[Verity Local TTS] Failed to initialize local AI engine (sherpa-onnx unavailable?).");
            }

            // The Chinese voice reuses the espeak-ng data shipped inside piper.zip:
            // it already contains cmn_dict and the lang/sit/cmn voice.
            Path zhDir = tempDir.resolve("zh");
            if (extract("assets/verity/tts/piper-zh.zip", zhDir)) {
                chineseEngine = SherpaBridge.createTts(
                        zhDir.resolve("zh_CN-huayan-medium.onnx").toAbsolutePath().toString(),
                        zhDir.resolve("zh_tokens_final.txt").toAbsolutePath().toString(),
                        tempDir.resolve("espeak-ng-data").toAbsolutePath().toString(),
                        2);
                if (chineseEngine != null) {
                    chineseRate = SherpaBridge.getSampleRate(chineseEngine, FALLBACK_SAMPLE_RATE);
                    LOGGER.info("[Verity Local TTS] Chinese (huayan) voice Initialized Successfully.");
                } else {
                    LOGGER.warn("[Verity Local TTS] Chinese voice unavailable, Chinese text falls back to English.");
                }
            }
        } catch (Throwable e) {
            LOGGER.error("[Verity Local TTS] Failed to initialize local AI engine!", e);
        }
    }

    private static boolean extract(String resource, Path destination) {
        try {
            InputStream zipStream = LocalTTSBuilder.class.getClassLoader().getResourceAsStream(resource);
            if (zipStream == null) {
                zipStream = LocalTTSBuilder.class.getResourceAsStream("/" + resource);
            }
            if (zipStream == null) {
                return false;
            }
            try (ZipInputStream zis = new ZipInputStream(zipStream)) {
                ZipEntry entry;
                while ((entry = zis.getNextEntry()) != null) {
                    Path resolvedPath = destination.resolve(entry.getName());
                    if (entry.isDirectory()) {
                        Files.createDirectories(resolvedPath, new FileAttribute[0]);
                        continue;
                    }
                    Files.createDirectories(resolvedPath.getParent(), new FileAttribute[0]);
                    Files.copy(zis, resolvedPath, StandardCopyOption.REPLACE_EXISTING);
                }
            }
            return true;
        } catch (Throwable e) {
            LOGGER.error("[Verity Local TTS] Failed to unpack " + resource, e);
            return false;
        }
    }

    // ------------------------------------------------------------------ script detection

    /** Characters a Mandarin Piper voice can pronounce (Han, CJK punctuation, full-width forms). */
    private static boolean isChinese(int codePoint) {
        if (Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN) {
            return true;
        }
        return (codePoint >= 0x3000 && codePoint <= 0x303F)     // CJK symbols and punctuation
                || (codePoint >= 0xFE30 && codePoint <= 0xFE4F) // CJK compatibility forms
                || (codePoint >= 0xFF00 && codePoint <= 0xFFEF) // full-width forms
                || codePoint == 0x2018 || codePoint == 0x2019  // ‘ ’
                || codePoint == 0x201C || codePoint == 0x201D  // “ ”
                || codePoint == 0x2026;                        // …
    }

    private record Segment(String text, boolean chinese) {
    }

    private static List<Segment> split(String text) {
        List<Segment> segments = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean currentChinese = false;
        boolean started = false;
        for (int i = 0; i < text.length(); ) {
            int codePoint = text.codePointAt(i);
            i += Character.charCount(codePoint);
            boolean chinese = isChinese(codePoint);
            boolean neutral = Character.isWhitespace(codePoint) || isNeutralPunctuation(codePoint);
            if (!started) {
                currentChinese = chinese;
                started = true;
            } else if (!neutral && chinese != currentChinese) {
                addSegment(segments, current.toString(), currentChinese);
                current.setLength(0);
                currentChinese = chinese;
            }
            current.appendCodePoint(codePoint);
        }
        addSegment(segments, current.toString(), currentChinese);
        return segments;
    }

    /** Latin punctuation shared by both voices — keep it with whatever run is open. */
    private static boolean isNeutralPunctuation(int codePoint) {
        return codePoint == '.' || codePoint == ',' || codePoint == '!' || codePoint == '?'
                || codePoint == ':' || codePoint == ';' || codePoint == '-' || codePoint == '\''
                || codePoint == '"' || codePoint == '(' || codePoint == ')';
    }

    private static void addSegment(List<Segment> segments, String text, boolean chinese) {
        String trimmed = text.strip();
        if (trimmed.isEmpty()) {
            return;
        }
        boolean hasContent = trimmed.chars()
                .anyMatch(c -> Character.isLetterOrDigit(c) || c > 0x2E80);
        if (hasContent) {
            segments.add(new Segment(trimmed, chinese));
        }
    }

    // ------------------------------------------------------------------ synthesis

    public static byte[] generateSpeech(String text) {
        if (!initialised) {
            LOGGER.info("[Verity Local TTS] Lazy loading offline AI engine...");
            init();
        }
        if (englishEngine == null && chineseEngine == null) {
            LOGGER.error("[Verity Local TTS] Engine failed to lazy load! Aborting.");
            return null;
        }
        try {
            List<Segment> segments = split(text == null ? "" : text);
            if (segments.isEmpty()) {
                return null;
            }

            List<float[]> parts = new ArrayList<>();
            float targetRate = 0.0f;
            for (Segment segment : segments) {
                Object engine = segment.chinese() ? chineseEngine : englishEngine;
                float rate = segment.chinese() ? chineseRate : englishRate;
                if (engine == null) {
                    engine = segment.chinese() ? englishEngine : chineseEngine;
                    rate = segment.chinese() ? englishRate : chineseRate;
                }
                if (engine == null) {
                    continue;
                }
                float[] samples = synthesize(engine, segment.text());
                if (samples == null || samples.length == 0) {
                    continue;
                }
                if (parts.isEmpty()) {
                    targetRate = rate;
                }
                if (rate != targetRate) {
                    samples = resample(samples, rate, targetRate);
                }
                parts.add(samples);
            }
            if (parts.isEmpty()) {
                return null;
            }

            int gap = Math.round(SEGMENT_GAP_SECONDS * targetRate);
            int totalLength = gap * Math.max(0, parts.size() - 1);
            for (float[] part : parts) {
                totalLength += part.length;
            }
            float[] mixed = new float[totalLength];
            int cursor = 0;
            for (int i = 0; i < parts.size(); i++) {
                if (i > 0) {
                    cursor += gap;
                }
                float[] part = parts.get(i);
                System.arraycopy(part, 0, mixed, cursor, part.length);
                cursor += part.length;
            }

            lastRate = targetRate;
            byte[] pcmData = new byte[mixed.length * 2];
            for (int i = 0; i < mixed.length; ++i) {
                float clamped = Math.max(-1.0f, Math.min(1.0f, mixed[i]));
                short val = (short) (clamped * 32767.0f);
                pcmData[i * 2] = (byte) (val & 0xFF);
                pcmData[i * 2 + 1] = (byte) (val >> 8 & 0xFF);
            }
            return pcmData;
        } catch (Throwable e) {
            LOGGER.error("[Verity Local TTS] Speech generation crashed!", e);
            return null;
        }
    }

    private static float[] synthesize(Object engine, String text) {
        try {
            synchronized (engine) {
                return SherpaBridge.generate(engine, text);
            }
        } catch (Throwable e) {
            LOGGER.error("[Verity Local TTS] Failed to synthesise " + text, e);
            return null;
        }
    }

    /** Linear resampling; only needed when the two bundled voices disagree on their rate. */
    private static float[] resample(float[] input, float fromRate, float toRate) {
        int length = Math.max(1, Math.round(input.length * (toRate / fromRate)));
        float[] output = new float[length];
        double ratio = (double) input.length / (double) length;
        for (int i = 0; i < length; i++) {
            double position = i * ratio;
            int low = (int) position;
            int high = Math.min(low + 1, input.length - 1);
            double fraction = position - low;
            output[i] = (float) (input[low] * (1.0 - fraction) + input[high] * fraction);
        }
        return output;
    }

    public static AudioFormat getFormat() {
        return new AudioFormat(lastRate > 0.0f ? lastRate : FALLBACK_SAMPLE_RATE, 16, 1, true, false);
    }
}
