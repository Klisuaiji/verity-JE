/*
 * Ported from Verity 6.1 (Forge 1.20.1) to NeoForge 1.21.1.
 *
 * Offline TTS (Piper / VITS through Sherpa-ONNX). 6.1 links against
 * com.k2fsa.sherpa.onnx directly; this port keeps the existing reflective
 * SherpaBridge so the mod still compiles and runs when the optional
 * sherpa-onnx jar is absent — voice then degrades to silence instead of
 * crashing the game.
 *
 * The English "ryan" voice is no longer baked into the jar. The pack is fetched
 * once into <gameDir>/verity/voice and reused from there, which keeps the
 * download small; a missing or half-written pack simply means silence until the
 * fetch succeeds. `-Dverity.voicePackUrl=` overrides the download source, which
 * is how the automated self-test points at a local file server.
 */
package varmite.verity.entity.llm.builder;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.sound.sampled.AudioFormat;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import varmite.verity.entity.AI.SherpaBridge;

public class LocalTTSBuilder {
    private static final Logger LOGGER = LoggerFactory.getLogger(LocalTTSBuilder.class);
    private static final float FALLBACK_SAMPLE_RATE = 22050.0f;

    /** Name of the engine directory inside the downloaded pack. */
    private static final String PACK_NAME = "piper-en.zip";
    private static final String DEFAULT_PACK_URL =
            "https://github.com/Klisuaiji/verity-JE/releases/download/voice-pack/" + PACK_NAME;
    /** Anything smaller than this is a stub page, not a voice pack. */
    private static final long MIN_PACK_BYTES = 50_000_000L;
    private static final String MODEL_FILE = "en_US-ryan-medium.onnx";
    private static final String TOKENS_FILE = "tokens.txt";
    private static final String ESPEAK_DIR = "espeak-ng-data";

    private static volatile Object engine;
    private static volatile float engineRate = FALLBACK_SAMPLE_RATE;
    private static volatile float lastRate = FALLBACK_SAMPLE_RATE;
    private static volatile boolean initialised;
    private static volatile boolean preparationStarted;
    private static volatile boolean preparationDone;

    /** Kick off preparation without blocking the caller; safe to call from the render thread. */
    public static synchronized void init() {
        if (initialised) {
            return;
        }
        initialised = true;
        if (!SherpaBridge.isAvailable()) {
            LOGGER.warn("[Verity Local TTS] sherpa-onnx is not installed; local voice stays silent.");
            return;
        }
        Thread thread = new Thread(LocalTTSBuilder::prepare, "verity-tts-bootstrap");
        thread.setDaemon(true);
        thread.start();
    }

    public static Path voiceDirectory() {
        return FMLPaths.GAMEDIR.get().resolve("verity").resolve("voice");
    }

    private static Path packPath() {
        return voiceDirectory().resolve(PACK_NAME);
    }

    private static Path engineDirectory() {
        return voiceDirectory().resolve("engine");
    }

    private static void prepare() {
        synchronized (LocalTTSBuilder.class) {
            if (preparationStarted) {
                return;
            }
            preparationStarted = true;
        }
        try {
            Path engineDir = engineDirectory();
            if (!isUnpacked(engineDir) && !unpackIfCached(engineDir)) {
                return;
            }
            load(engineDir);
        } catch (Throwable e) {
            LOGGER.error("[Verity Local TTS] Failed to prepare the offline voice.", e);
        } finally {
            preparationDone = true;
        }
    }

    /**
     * Blocks until the model is loaded (or preparation failed). Only the Developer Mode
     * self-test uses this: on a first launch the pack is still downloading when the
     * self-test fires, and reporting "no audio" at that point is just noise.
     */
    public static boolean awaitReady(long timeoutMillis) {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (!preparationDone && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(100L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return engine != null;
    }

    private static boolean isUnpacked(Path engineDir) {
        return Files.isRegularFile(engineDir.resolve(MODEL_FILE))
                && Files.isRegularFile(engineDir.resolve(TOKENS_FILE))
                && Files.isDirectory(engineDir.resolve(ESPEAK_DIR));
    }

    /** Unpack the pack if it is already on disk; download it first when it is not. */
    private static boolean unpackIfCached(Path engineDir) {
        Path pack = packPath();
        if (!Files.isRegularFile(pack) || sizeOf(pack) < MIN_PACK_BYTES) {
            notifyPlayer("verity.voice.downloading");
            if (!download(pack)) {
                notifyPlayer("verity.voice.failed");
                return false;
            }
        }
        if (!extract(pack, engineDir)) {
            // A corrupt pack is worse than no pack: drop it so the next launch retries.
            try {
                Files.deleteIfExists(pack);
            } catch (Throwable ignored) {
                // Nothing useful to do; the next attempt reports the same failure.
            }
            return false;
        }
        return true;
    }

    private static long sizeOf(Path path) {
        try {
            return Files.size(path);
        } catch (Throwable e) {
            return 0L;
        }
    }

    private static boolean download(Path target) {
        String url = System.getProperty("verity.voicePackUrl", DEFAULT_PACK_URL);
        Path part = target.resolveSibling(PACK_NAME + ".part");
        LOGGER.info("[Verity Local TTS] Voice pack missing; fetching {} from {}", PACK_NAME, url);
        try {
            Files.createDirectories(target.getParent());
            Files.deleteIfExists(part);
            HttpClient client = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(30))
                    .build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMinutes(10))
                    .header("User-Agent", "verity-je/voice-pack")
                    .GET()
                    .build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                LOGGER.error("[Verity Local TTS] Voice pack download returned HTTP {}.", response.statusCode());
                closeQuietly(response.body());
                return false;
            }
            long total = response.headers().firstValueAsLong("Content-Length").orElse(-1L);
            long written = 0L;
            int lastLogged = -1;
            try (InputStream in = response.body()) {
                java.io.OutputStream out = Files.newOutputStream(part);
                try {
                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                        written += read;
                        int percent = total > 0 ? (int) (written * 100L / total) : -1;
                        if (percent >= 0 && percent / 10 != lastLogged / 10) {
                            lastLogged = percent;
                            LOGGER.info("[Verity Local TTS] Voice pack {}% ({} / {} bytes)", percent, written, total);
                        }
                    }
                } finally {
                    out.close();
                }
            }
            if (written < MIN_PACK_BYTES) {
                LOGGER.error("[Verity Local TTS] Voice pack is only {} bytes; not a voice pack.", written);
                Files.deleteIfExists(part);
                return false;
            }
            // Make sure it is a readable archive before replacing the real file.
            try (ZipFile zip = new ZipFile(part.toFile())) {
                if (zip.getEntry(MODEL_FILE) == null) {
                    LOGGER.error("[Verity Local TTS] Voice pack downloaded but {} is inside it.", MODEL_FILE);
                    Files.deleteIfExists(part);
                    return false;
                }
            }
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            LOGGER.info("[Verity Local TTS] Voice pack ready ({} bytes).", written);
            return true;
        } catch (Throwable e) {
            LOGGER.error("[Verity Local TTS] Could not download the voice pack.", e);
            try {
                Files.deleteIfExists(part);
            } catch (Throwable ignored) {
                // Leftover partial file, harmless.
            }
            return false;
        }
    }

    private static boolean extract(Path pack, Path destination) {
        try {
            Files.createDirectories(destination);
            try (ZipFile zip = new ZipFile(pack.toFile())) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    Path resolved = destination.resolve(entry.getName());
                    if (entry.isDirectory()) {
                        Files.createDirectories(resolved);
                        continue;
                    }
                    Files.createDirectories(resolved.getParent());
                    try (InputStream in = zip.getInputStream(entry)) {
                        Files.copy(in, resolved, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
            }
            LOGGER.info("[Verity Local TTS] Voice pack unpacked into {}", destination);
            return true;
        } catch (Throwable e) {
            LOGGER.error("[Verity Local TTS] Failed to unpack " + PACK_NAME, e);
            return false;
        }
    }

    private static void load(Path engineDir) {
        Object created = SherpaBridge.createTts(
                engineDir.resolve(MODEL_FILE).toAbsolutePath().toString(),
                engineDir.resolve(TOKENS_FILE).toAbsolutePath().toString(),
                engineDir.resolve(ESPEAK_DIR).toAbsolutePath().toString(),
                2);
        if (created == null) {
            LOGGER.error("[Verity Local TTS] Failed to initialize Piper engine.");
            return;
        }
        engine = created;
        engineRate = SherpaBridge.getSampleRate(created, FALLBACK_SAMPLE_RATE);
        LOGGER.info("[Verity Local TTS] Piper Engine Initialized Successfully ({} Hz).", engineRate);
        notifyPlayer("verity.voice.ready");
    }

    private static void notifyPlayer(String key) {
        try {
            Minecraft minecraft = Minecraft.getInstance();
            minecraft.execute(() -> {
                if (minecraft.player == null) {
                    return;
                }
                minecraft.player.displayClientMessage(
                        Component.translatable(key).withStyle(ChatFormatting.GRAY), false);
            });
        } catch (Throwable e) {
            // Not on a client thread (or no client at all) — the log line is enough.
            LOGGER.debug("[Verity Local TTS] Could not show '{}' to the player.", key, e);
        }
    }

    private static void closeQuietly(InputStream stream) {
        try {
            stream.close();
        } catch (Throwable ignored) {
            // Nothing to recover from.
        }
    }

    // ------------------------------------------------------------------ synthesis

    public static byte[] generateSpeech(String text) {
        if (!initialised) {
            init();
        }
        Object current = engine;
        if (current == null) {
            // The pack is still downloading, or sherpa is absent: silence, never a crash.
            return null;
        }
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            float[] samples = synthesize(current, text);
            if (samples == null || samples.length == 0) {
                return null;
            }
            lastRate = engineRate > 0.0f ? engineRate : FALLBACK_SAMPLE_RATE;
            byte[] pcmData = new byte[samples.length * 2];
            for (int i = 0; i < samples.length; ++i) {
                float clamped = Math.max(-1.0f, Math.min(1.0f, samples[i]));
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

    private static float[] synthesize(Object target, String text) {
        try {
            synchronized (target) {
                return SherpaBridge.generate(target, text);
            }
        } catch (Throwable e) {
            LOGGER.error("[Verity Local TTS] Failed to synthesise " + text, e);
            return null;
        }
    }

    public static AudioFormat getFormat() {
        return new AudioFormat(lastRate > 0.0f ? lastRate : FALLBACK_SAMPLE_RATE, 16, 1, true, false);
    }
}
