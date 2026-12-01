package varmite.verity.entity.llm.builder;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import net.neoforged.fml.loading.FMLPaths;
import varmite.verity.Verity;

/**
 * Unpacks the bundled sherpa-onnx speech-recognition model next to the config file.
 *
 * <p>The zip is ~40 MB, so it is only extracted once: the presence of the token table
 * ({@code tiny.en-tokens.txt}) marks a complete extraction. The previous guard tested for
 * a directory named {@code "am"} that does not exist in the archive, so the model was
 * re-extracted from the jar on every launch.
 */
public final class ModelExtractor {
    private static final String MARKER_FILE = "tiny.en-tokens.txt";

    private ModelExtractor() {
    }

    /** @return the directory holding the extracted STT model. */
    public static synchronized Path getOrExtractModel() {
        Path modelDir = FMLPaths.CONFIGDIR.get().resolve("verity").resolve("sherpa-model");
        if (Files.exists(modelDir.resolve(MARKER_FILE))) {
            return modelDir;
        }
        Verity.LOGGER.info("First launch of the local STT model, unpacking into {}", modelDir);
        try {
            Files.createDirectories(modelDir);
            try (InputStream is = ModelExtractor.class.getResourceAsStream(
                    "/assets/verity/sherpa-model.zip")) {
                if (is == null) {
                    throw new IllegalStateException("assets/verity/sherpa-model.zip is missing from the jar");
                }
                try (ZipInputStream zip = new ZipInputStream(is)) {
                    ZipEntry entry;
                    while ((entry = zip.getNextEntry()) != null) {
                        Path target = modelDir.resolve(entry.getName()).normalize();
                        // zip slip guard: never write outside the model directory
                        if (!target.startsWith(modelDir)) {
                            continue;
                        }
                        if (entry.isDirectory()) {
                            Files.createDirectories(target);
                            continue;
                        }
                        Files.createDirectories(target.getParent());
                        Files.copy(zip, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
            }
            Verity.LOGGER.info("Local STT model unpacked");
        } catch (Exception e) {
            Verity.LOGGER.error("Failed to extract the bundled STT model", e);
        }
        return modelDir;
    }
}
