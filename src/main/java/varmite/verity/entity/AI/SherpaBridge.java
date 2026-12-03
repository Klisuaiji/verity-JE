package varmite.verity.entity.AI;

import java.lang.reflect.Method;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reflection-based bridge to the optional Sherpa-ONNX offline speech engine
 * (com.k2fsa.sherpa.onnx). The verity mod compiles WITHOUT the sherpa-onnx
 * jars on the classpath; all access to that library happens reflectively here
 * so that, when the native engine is absent at runtime, voice features simply
 * degrade instead of crashing the mod.
 *
 * <p>The sherpa builders are {@code XxxConfig.Builder}; their setters are
 * declared on the Builder, not on the config class, so every setter has to be
 * resolved against the receiver's own class.
 */
public final class SherpaBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger(SherpaBridge.class);
    private static final String PKG = "com.k2fsa.sherpa.onnx.";

    private SherpaBridge() {
    }

    /** @return true if the Sherpa-ONNX classes are present on the classpath. */
    public static boolean isAvailable() {
        try {
            Class.forName(PKG + "OfflineRecognizer");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------------------------------------------------------------- reflection helpers

    private static Object call(Object target, String name, Class<?> paramType, Object arg) throws Exception {
        Method m = target.getClass().getMethod(name, paramType);
        return m.invoke(target, arg);
    }

    private static Object callStr(Object target, String name, String arg) throws Exception {
        return call(target, name, String.class, arg);
    }

    private static Object callInt(Object target, String name, int arg) throws Exception {
        return call(target, name, int.class, arg);
    }

    private static Object callBool(Object target, String name, boolean arg) throws Exception {
        return call(target, name, boolean.class, arg);
    }

    private static Object callNoArg(Object target, String name) throws Exception {
        return target.getClass().getMethod(name).invoke(target);
    }

    private static Object builder(String configName) throws Exception {
        Class<?> c = Class.forName(PKG + configName);
        return c.getMethod("builder").invoke(null);
    }

    // ---------------------------------------------------------------- STT

    public static Object createRecognizer(String encoder, String decoder, String tokens, int numThreads) {
        try {
            Object w = builder("OfflineWhisperModelConfig");
            w = callStr(w, "setEncoder", encoder);
            w = callStr(w, "setDecoder", decoder);
            w = callNoArg(w, "build");

            Object m = builder("OfflineModelConfig");
            m = call(m, "setWhisper", Class.forName(PKG + "OfflineWhisperModelConfig"), w);
            m = callStr(m, "setTokens", tokens);
            m = callInt(m, "setNumThreads", numThreads);
            m = callBool(m, "setDebug", false);
            m = callNoArg(m, "build");

            Object c = builder("OfflineRecognizerConfig");
            c = call(c, "setOfflineModelConfig", Class.forName(PKG + "OfflineModelConfig"), m);
            c = callNoArg(c, "build");

            Class<?> cfgClass = Class.forName(PKG + "OfflineRecognizerConfig");
            Class<?> rec = Class.forName(PKG + "OfflineRecognizer");
            return rec.getConstructor(cfgClass).newInstance(c);
        } catch (Throwable t) {
            LOGGER.error("[Verity] Failed to build Sherpa-ONNX recognizer", t);
            return null;
        }
    }

    public static String recognize(Object recognizer, float[] samples, int sampleRate) {
        try {
            Class<?> rec = recognizer.getClass();
            Object stream = callNoArg(recognizer, "createStream");
            Class<?> streamCls = stream.getClass();
            streamCls.getMethod("acceptWaveform", float[].class, int.class).invoke(stream, samples, sampleRate);
            rec.getMethod("decode", streamCls).invoke(recognizer, stream);
            Object result = rec.getMethod("getResult", streamCls).invoke(recognizer, stream);
            String text = (String) callNoArg(result, "getText");
            streamCls.getMethod("release").invoke(stream);
            return text;
        } catch (Throwable t) {
            LOGGER.error("[Verity STT] Failed to process speech locally with Sherpa.", t);
            return null;
        }
    }

    // ---------------------------------------------------------------- TTS

    public static Object createTts(String model, String tokens, String dataDir, int numThreads) {
        try {
            Object v = builder("OfflineTtsVitsModelConfig");
            v = callStr(v, "setModel", model);
            v = callStr(v, "setTokens", tokens);
            v = callStr(v, "setDataDir", dataDir);
            v = callNoArg(v, "build");

            Object m = builder("OfflineTtsModelConfig");
            m = call(m, "setVits", Class.forName(PKG + "OfflineTtsVitsModelConfig"), v);
            m = callInt(m, "setNumThreads", numThreads);
            m = callBool(m, "setDebug", false);
            m = callNoArg(m, "build");

            Object c = builder("OfflineTtsConfig");
            c = call(c, "setModel", Class.forName(PKG + "OfflineTtsModelConfig"), m);
            c = callNoArg(c, "build");

            Class<?> cfgClass = Class.forName(PKG + "OfflineTtsConfig");
            Class<?> tts = Class.forName(PKG + "OfflineTts");
            return tts.getConstructor(cfgClass).newInstance(c);
        } catch (Throwable t) {
            LOGGER.error("[Verity Local TTS] Failed to build Sherpa-ONNX TTS engine", t);
            return null;
        }
    }

    public static float[] generate(Object tts, String text) {
        try {
            Object audio = tts.getClass().getMethod("generate", String.class).invoke(tts, text);
            if (audio == null) {
                return null;
            }
            return (float[]) callNoArg(audio, "getSamples");
        } catch (Throwable t) {
            LOGGER.error("[Verity Local TTS] Failed to generate speech", t);
            return null;
        }
    }

    public static float getSampleRate(Object tts, float fallback) {
        try {
            Object r = tts.getClass().getMethod("getSampleRate").invoke(tts);
            return ((Number) r).floatValue();
        } catch (Throwable t) {
            return fallback;
        }
    }
}
