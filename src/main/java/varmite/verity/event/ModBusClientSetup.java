/*
 * Rewritten for NeoForge 1.21.1 GUI Layers API.
 */
package varmite.verity.event;
import net.neoforged.fml.common.EventBusSubscriber;
import varmite.verity.Verity;

import java.util.Map;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.components.toasts.SystemToast.SystemToastId;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.entity.EntityType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import java.util.TreeSet;
import varmite.verity.client.render.BedrockPolyMesh;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import varmite.verity.client.AudioHudRenderer;
import varmite.verity.client.VerityPreviewTexture;
import varmite.verity.VerityConfig;
import varmite.verity.entity.llm.AiAPI;
import varmite.verity.entity.llm.builder.LocalTTSBuilder;
import varmite.verity.entity.ModEntities;
import varmite.verity.entity.veritybox.rendering.BoxRenderer;
import varmite.verity.entity.utils.SphereEntityRenderer;
import varmite.verity.entity.demon.rendering.VerityDemonRenderer;
import varmite.verity.entity.verity.rendering.VerityEntityTexture;
import varmite.verity.client.gui.KarmaHudOverlay;
import varmite.verity.client.gui.OllamaProgressHud;
import varmite.verity.ollama.OllamaModels;
import varmite.verity.ollama.OllamaSetupManager;
import varmite.verity.environment.items.UnshadedBakedModel;

@EventBusSubscriber(modid="verity", value={Dist.CLIENT})
public class ModBusClientSetup {
    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer((EntityType)ModEntities.VERITY_ENTITY.get(), SphereEntityRenderer::new);
        event.registerEntityRenderer((EntityType)ModEntities.BOX_ENTITY.get(), BoxRenderer::new);
        event.registerEntityRenderer((EntityType)ModEntities.VERITY_DEMON_ENTITY.get(), VerityDemonRenderer::new);
    }

    @SubscribeEvent
    public static void registerGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(ResourceLocation.fromNamespaceAndPath("verity", "karma_hud"), KarmaHudOverlay.HUD_KARMA);
        event.registerAbove(VanillaGuiLayers.HOTBAR, ResourceLocation.fromNamespaceAndPath("verity", "audio_hud"), AudioHudRenderer.LAYER);
        event.registerAboveAll(ResourceLocation.fromNamespaceAndPath("verity", "ollama_progress"), OllamaProgressHud.HUD);
    }

    @SubscribeEvent
    public static void onModifyBakingResult(ModelEvent.ModifyBakingResult event) {
        ResourceLocation verityItemId = ResourceLocation.fromNamespaceAndPath("verity", "verity_item");
        for (Map.Entry<ModelResourceLocation, BakedModel> entry : event.getModels().entrySet()) {
            ModelResourceLocation key = entry.getKey();
            if (!key.id().getNamespace().equals(verityItemId.getNamespace()) || !key.id().getPath().equals(verityItemId.getPath())) continue;
            event.getModels().put(key, new UnshadedBakedModel((BakedModel)entry.getValue()));
        }
    }

    // 6.0.0-beta.8 — drop the baked poly_mesh cache on resource reload (F3+T,
    // resource pack changes), otherwise edited geometry would never be picked up.
    @SubscribeEvent
    public static void registerReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((PreparableReloadListener)((ResourceManagerReloadListener)manager -> BedrockPolyMesh.clearCache()));
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(VerityPreviewTexture::init);
        event.enqueueWork(VerityEntityTexture::init);
        event.enqueueWork(() -> {
            Verity.LOGGER.info("[Verity Boot] FMLClientSetupEvent fired! Starting STT Init...");
            AiAPI.initLocalSTT();
        });
        event.enqueueWork(ModBusClientSetup::initOllamaSetup);
        event.enqueueWork(ModBusClientSetup::runVoiceSelfTest);
    }

    /**
     * Developer Mode runs one throw-away synthesis at startup and logs the result. It
     * also warms the offline voice (and triggers the one-off model download) so the
     * first spoken line in game is instant, and it makes "the voice is silent / broken"
     * reports diagnosable from the log alone.
     */
    /**
     * Developer Mode dumps the advancement picture once per session: what the server
     * loaded and what actually reached the client. A missing root, a data-pack parse
     * error and a visibility rule that hides the whole tab all look identical in game
     * ("no achievements"), and this log line separates them.
     */
    private static boolean advancementSnapshotDone;

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (advancementSnapshotDone || !VerityConfig.DEV_MODE.get()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.getConnection() == null) {
            return;
        }
        advancementSnapshotDone = true;

        var server = minecraft.getSingleplayerServer();
        if (server != null) {
            TreeSet<String> loaded = new TreeSet<>();
            for (AdvancementHolder holder : server.getAdvancements().getAllAdvancements()) {
                if (holder.id().getNamespace().equals(Verity.MOD_ID)) {
                    loaded.add(holder.id().toString());
                }
            }
            Verity.LOGGER.info("[Verity Advancements] Server loaded {} verity advancements: {}", loaded.size(), loaded);
        }

        var tree = minecraft.getConnection().getAdvancements().getTree();
        TreeSet<String> received = new TreeSet<>();
        int roots = 0;
        for (AdvancementNode node : tree.roots()) {
            roots++;
        }
        for (AdvancementNode node : tree.nodes()) {
            if (node.holder().id().getNamespace().equals(Verity.MOD_ID)) {
                boolean hasDisplay = node.holder().value().display().isPresent();
                received.add(node.holder().id() + (node.holder().value().isRoot() ? " [root]" : "")
                        + (hasDisplay ? " [display]" : " [NO-DISPLAY]"));
            }
        }
        Verity.LOGGER.info("[Verity Advancements] Client tree: {} roots, {} verity nodes: {}", roots,
                received.size(), received);
    }

    private static void runVoiceSelfTest() {
        if (!VerityConfig.DEV_MODE.get()) {
            return;
        }
        Thread thread = new Thread(() -> {
            String sample = "Hello, I am Verity.";
            LocalTTSBuilder.init();
            if (!LocalTTSBuilder.awaitReady(120_000L)) {
                Verity.LOGGER.error("[Verity Local TTS] Dev-mode voice self-test produced no audio.");
                return;
            }
            long started = System.currentTimeMillis();
            byte[] pcm = LocalTTSBuilder.generateSpeech(sample);
            long elapsed = System.currentTimeMillis() - started;
            if (pcm == null || pcm.length == 0) {
                Verity.LOGGER.error("[Verity Local TTS] Dev-mode voice self-test produced no audio.");
                return;
            }
            float rate = LocalTTSBuilder.getFormat().getSampleRate();
            long millis = (long) (pcm.length / 2) * 1000L / (long) rate;
            Verity.LOGGER.info("[Verity Local TTS] Dev-mode voice self-test: {} ms of audio at {} Hz ({} ms wall clock).",
                    millis, rate, elapsed);
        }, "verity-tts-selftest");
        thread.setDaemon(true);
        thread.start();
    }

    private static void initOllamaSetup() {
        Minecraft mc = Minecraft.getInstance();
        OllamaSetupManager.setMainThreadExecutor(mc::execute);
        OllamaSetupManager.setOnFinished(result -> {
            if (!OllamaProgressHud.isVisible()) {
                if (result.phase() == OllamaSetupManager.Phase.DONE || result.phase() == OllamaSetupManager.Phase.FAILED) {
                    SystemToast.add(mc.getToasts(), SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
                            Component.literal(result.title()), Component.literal(result.detail()));
                }
            }
        });
        OllamaModels.refreshAsync(OllamaSetupManager.endpoint());
    }
}
