package varmite.verity.network;

import net.minecraft.client.Minecraft;
import varmite.verity.Verity;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import varmite.verity.entity.llm.AiAPI;
import varmite.verity.entity.verity.VerityEntity;
import varmite.verity.network.PlayTtsPayload;

public class PlayTtsClientHandler {
    public static void handlePacket(PlayTtsPayload payload) {
        VerityEntity v;
        VerityEntity verityMob;
        LocalPlayer localPlayer = Minecraft.getInstance().player;
        if (localPlayer == null) {
            Verity.LOGGER.info("[VERITY DEBUG] Client received payload, but localPlayer is null!");
            return;
        }
        Verity.LOGGER.info("[VERITY DEBUG] Client successfully received TTS Payload: " + payload.text());
        Entity entity = localPlayer.level().getEntity(payload.entityId());
        VerityEntity verityEntity = verityMob = entity instanceof VerityEntity ? (v = (VerityEntity)entity) : null;
        if (verityMob == null) {
            Verity.LOGGER.info("[VERITY DEBUG] Verity not found physically in world. Playing as 'Voice in Head'.");
        }
        AiAPI.playTTS((String)payload.text(), (Player)localPlayer, (VerityEntity)verityMob);
    }
}

